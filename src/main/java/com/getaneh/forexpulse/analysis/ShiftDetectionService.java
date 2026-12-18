
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class ShiftDetectionService {

    private static final int RECENT_CANDLE_WINDOW = 3;
    private static final int MAX_REFERENCE_SWING_AGE_CANDLES = 20;

    private final MarketTrendService marketTrendService;
    private final LiquidityAnalysisService liquidityAnalysisService;

    public ShiftDetectionService(
            MarketTrendService marketTrendService,
            LiquidityAnalysisService liquidityAnalysisService) {

        this.marketTrendService = marketTrendService;
        this.liquidityAnalysisService = liquidityAnalysisService;
    }

    public ShiftResult analyze(String symbol, String timeframe) {

        if (symbol == null || symbol.isBlank()
                || timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Symbol and timeframe are required."
            );
        }

        MarketTrendService.MarketAnalysisContext context =
                marketTrendService.analyzeContext(
                        symbol.trim().toUpperCase(Locale.ROOT),
                        timeframe.trim().toUpperCase(Locale.ROOT)
                );

        return analyze(context);
    }

    public ShiftResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        validateContext(context);

        LiquidityAnalysisService.LiquidityResult liquidity =
                liquidityAnalysisService.analyze(context);

        return analyze(context, liquidity);
    }

    public ShiftResult analyze(
            MarketTrendService.MarketAnalysisContext context,
            LiquidityAnalysisService.LiquidityResult liquidity) {

        validateContext(context);

        MarketTrendService.TrendResult trend = context.trend();

        String symbol = trend.symbol();
        String timeframe = trend.timeframe();

        if (liquidity == null || liquidity.latestSweep() == null) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "NO_LIQUIDITY_SWEEP", null
            );
        }

        LiquidityAnalysisService.SweepResult sweep =
                liquidity.latestSweep();

        if (sweep.direction() == null
                || sweep.direction()
                == LiquidityAnalysisService.SweepDirection.NONE
                || sweep.sweptLevel() == null
                || sweep.candleTime() == null) {

            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "LIQUIDITY_SWEEP_MISSING_REFERENCE_DATA",
                    null
            );
        }

        boolean bullishSweep =
                sweep.direction()
                        == LiquidityAnalysisService.SweepDirection.BULLISH;

        boolean bearishSweep =
                sweep.direction()
                        == LiquidityAnalysisService.SweepDirection.BEARISH;

        if (!bullishSweep && !bearishSweep) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "UNSUPPORTED_LIQUIDITY_SWEEP_DIRECTION",
                    sweep.sweptLevel()
            );
        }

        List<MarketPrice> candles =
                getChronologicalCandles(context);

        List<MarketPrice> recentCandles =
                getRecentCandles(candles);

        if (recentCandles.size() < RECENT_CANDLE_WINDOW) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "INSUFFICIENT_VALID_CANDLES",
                    null
            );
        }

        MarketPrice sweepCandle = recentCandles.stream()
                .filter(candle ->
                        candle.getCandleTime().isEqual(
                                sweep.candleTime()
                        )
                )
                .findFirst()
                .orElse(null);

        if (sweepCandle == null) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "LIQUIDITY_SWEEP_NOT_WITHIN_LAST_3_CANDLES",
                    sweep.sweptLevel()
            );
        }

        BigDecimal sweptLevel = sweep.sweptLevel();

        /*
         * First verify that the reported sweep actually happened.
         *
         * Bullish:
         * Price moves below sell-side liquidity and closes back above it.
         *
         * Bearish:
         * Price moves above buy-side liquidity and closes back below it.
         */
        boolean genuineSweep = bullishSweep
                ? sweepCandle.getLow().compareTo(sweptLevel) < 0
                : sweepCandle.getHigh().compareTo(sweptLevel) > 0;

        if (!genuineSweep) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "LIQUIDITY_LEVEL_NOT_GENUINELY_SWEPT",
                    sweptLevel
            );
        }

        boolean reclaimedLevel = bullishSweep
                ? sweepCandle.getClose().compareTo(sweptLevel) > 0
                : sweepCandle.getClose().compareTo(sweptLevel) < 0;

        if (!reclaimedLevel) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "SWEEP_CANDLE_DID_NOT_RECLAIM_LIQUIDITY_LEVEL",
                    sweptLevel
            );
        }

        /*
         * Do not use the previous trend direction, BOS,
         * or HH/HL/LH/LL classification.
         *
         * Bullish sweep requires a confirmed HIGH before the sweep.
         * Bearish sweep requires a confirmed LOW before the sweep.
         */
        String requiredSwingType =
                bullishSweep ? "HIGH" : "LOW";

        List<MarketTrendService.SwingPoint> swingPoints =
                getAvailableSwingPoints(context, requiredSwingType);

        MarketTrendService.SwingPoint referenceSwing =
                findReferenceSwing(
                        swingPoints,
                        requiredSwingType,
                        sweep.candleTime()
                );

        if (referenceSwing == null) {
            boolean referenceExists = swingPoints.stream()
                    .anyMatch(point ->
                            point.candleTime() != null
                    );

            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    referenceExists
                            ? "REFERENCE_SWING_DOES_NOT_PRECEDE_LIQUIDITY_SWEEP"
                            : "NO_CONFIRMED_OPPOSITE_SWING_FOR_SHIFT",
                    sweptLevel
            );
        }

        /*
         * Freshness is measured using completed candle positions,
         * not wall-clock minutes. This works across 15M, 1H, 4H and 1D.
         */
        int referenceIndex = findCandleIndex(
                candles,
                referenceSwing.candleTime()
        );

        int sweepIndex = findCandleIndex(
                candles,
                sweep.candleTime()
        );

        if (referenceIndex < 0 || sweepIndex < 0
                || sweepIndex <= referenceIndex) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "REFERENCE_SWING_NOT_FOUND_IN_CANDLE_HISTORY",
                    referenceSwing.price()
            );
        }

        int referenceAge = sweepIndex - referenceIndex;

        if (referenceAge > MAX_REFERENCE_SWING_AGE_CANDLES) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "REFERENCE_SWING_TOO_OLD",
                    referenceSwing.price()
            );
        }

        /*
         * Structural confirmation must happen after the sweep.
         *
         * Bullish: a later candle closes above the reference HIGH.
         * Bearish: a later candle closes below the reference LOW.
         */
        MarketPrice confirmingCandle = recentCandles.stream()
                .filter(candle ->
                        candle.getCandleTime().isAfter(
                                sweep.candleTime()
                        )
                )
                .filter(candle ->
                        bullishSweep
                                ? candle.getClose().compareTo(
                                        referenceSwing.price()
                                ) > 0
                                : candle.getClose().compareTo(
                                        referenceSwing.price()
                                ) < 0
                )
                .findFirst()
                .orElse(null);

        if (confirmingCandle == null) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "OPPOSITE_SWEEP_WITHOUT_POST_SWEEP_STRUCTURAL_BREAK",
                    referenceSwing.price()
            );
        }

        /*
         * Reject the shift if a later completed candle closes
         * back through the broken structural reference.
         */
        boolean breakInvalidated = recentCandles.stream()
                .filter(candle ->
                        candle.getCandleTime().isAfter(
                                confirmingCandle.getCandleTime()
                        )
                )
                .anyMatch(candle ->
                        bullishSweep
                                ? candle.getClose().compareTo(
                                        referenceSwing.price()
                                ) <= 0
                                : candle.getClose().compareTo(
                                        referenceSwing.price()
                                ) >= 0
                );

        if (breakInvalidated) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "STRUCTURAL_BREAK_INVALIDATED_BY_LATER_CLOSE",
                    referenceSwing.price()
            );
        }

        String shiftDirection =
                bullishSweep ? "BULLISH" : "BEARISH";

        return result(
                symbol,
                timeframe,
                true,
                shiftDirection,
                "STRUCTURAL_SHIFT_CONFIRMED_AFTER_OPPOSITE_LIQUIDITY_SWEEP_AND_SWING_BREAK",
                referenceSwing.price()
        );
    }

    private List<MarketTrendService.SwingPoint> getAvailableSwingPoints(
            MarketTrendService.MarketAnalysisContext context,
            String requiredType) {

        List<MarketTrendService.SwingPoint> points =
                new ArrayList<>();

        if (context.allSwingPoints() != null) {
            points.addAll(context.allSwingPoints());
        }

        /*
         * Compatibility fallback:
         * Some existing callers populate the latest swing fields
         * in TrendResult without populating allSwingPoints.
         *
         * These are structural price references only.
         * No trend direction is read or used.
         */
        MarketTrendService.SwingPoint latestSwing =
                "HIGH".equals(requiredType)
                        ? context.trend().latestSwingHigh()
                        : context.trend().latestSwingLow();

        if (latestSwing != null) {
            points.add(latestSwing);
        }

        return points.stream()
                .filter(point -> point != null)
                .filter(point -> point.type() != null)
                .filter(point -> point.price() != null)
                .filter(point -> point.candleTime() != null)
                .filter(point ->
                        requiredType.equalsIgnoreCase(point.type())
                )
                .distinct()
                .toList();
    }

    private MarketTrendService.SwingPoint findReferenceSwing(
            List<MarketTrendService.SwingPoint> swingPoints,
            String requiredType,
            OffsetDateTime sweepTime) {

        if (swingPoints == null || swingPoints.isEmpty()
                || sweepTime == null) {
            return null;
        }

        return swingPoints.stream()
                .filter(point ->
                        requiredType.equalsIgnoreCase(point.type())
                )
                .filter(point ->
                        point.candleTime().isBefore(sweepTime)
                )
                .max(Comparator.comparing(
                        MarketTrendService.SwingPoint::candleTime
                ))
                .orElse(null);
    }

    private int findCandleIndex(
            List<MarketPrice> candles,
            OffsetDateTime candleTime) {

        for (int i = 0; i < candles.size(); i++) {
            if (candles.get(i).getCandleTime().isEqual(candleTime)) {
                return i;
            }
        }

        return -1;
    }

    private List<MarketPrice> getRecentCandles(
            List<MarketPrice> chronologicalCandles) {

        int startIndex = Math.max(
                0,
                chronologicalCandles.size() - RECENT_CANDLE_WINDOW
        );

        return new ArrayList<>(
                chronologicalCandles.subList(
                        startIndex,
                        chronologicalCandles.size()
                )
        );
    }

    private void validateContext(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context and trend are required."
            );
        }
    }

    private List<MarketPrice> getChronologicalCandles(
            MarketTrendService.MarketAnalysisContext context) {

        if (context.candlesNewestFirst() == null
                || context.candlesNewestFirst().isEmpty()) {
            return List.of();
        }

        List<MarketPrice> candles =
                new ArrayList<>(context.candlesNewestFirst());

        candles.removeIf(candle -> !hasValidOhlc(candle));

        candles.sort(
                Comparator.comparing(MarketPrice::getCandleTime)
        );

        return candles;
    }

    private boolean hasValidOhlc(MarketPrice candle) {

        if (candle == null
                || candle.getCandleTime() == null
                || candle.getOpen() == null
                || candle.getHigh() == null
                || candle.getLow() == null
                || candle.getClose() == null) {
            return false;
        }

        BigDecimal open = candle.getOpen();
        BigDecimal high = candle.getHigh();
        BigDecimal low = candle.getLow();
        BigDecimal close = candle.getClose();

        return high.compareTo(low) >= 0
                && high.compareTo(open) >= 0
                && high.compareTo(close) >= 0
                && low.compareTo(open) <= 0
                && low.compareTo(close) <= 0;
    }

    private ShiftResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            BigDecimal referenceLevel) {

        return new ShiftResult(
                symbol,
                timeframe,
                detected,
                direction,
                reason,
                referenceLevel,
                OffsetDateTime.now()
        );
    }

    public record ShiftResult(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            BigDecimal referenceLevel,
            OffsetDateTime analyzedAt
    ) {}
}
