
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

    private final MarketTrendService marketTrendService;
    private final LiquidityAnalysisService liquidityAnalysisService;

    public ShiftDetectionService(
            MarketTrendService marketTrendService,
            LiquidityAnalysisService liquidityAnalysisService) {

        this.marketTrendService = marketTrendService;
        this.liquidityAnalysisService = liquidityAnalysisService;
    }

    public ShiftResult analyze(String symbol, String timeframe) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required."
            );
        }

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Timeframe is required."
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

        List<MarketPrice> candles = getChronologicalCandles(context);

        if (candles.size() < RECENT_CANDLE_WINDOW) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "INSUFFICIENT_VALID_CANDLES",
                    null
            );
        }

        // Only the latest three valid candles can create a fresh Shift.
        List<MarketPrice> recentCandles =
                getRecentCandles(candles);

        // The liquidity sweep must itself be recent.
        MarketPrice sweepCandle = recentCandles.stream()
                .filter(candle ->
                        candle.getCandleTime().isEqual(sweep.candleTime())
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

        String previousTrend =
                normalizeTrendDirection(trend.direction());

        if ("NEUTRAL".equals(previousTrend)) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "NO_CLEAR_PREVIOUS_TREND",
                    sweep.sweptLevel()
            );
        }

        String sweepDirection = sweep.direction().name();

        boolean bullishPreviousTrend =
                "BULLISH".equals(previousTrend);

        boolean oppositeSweep =
                (bullishPreviousTrend && "BEARISH".equals(sweepDirection))
                || (!bullishPreviousTrend && "BULLISH".equals(sweepDirection));

        if (!oppositeSweep) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "SWEEP_NOT_AGAINST_PREVIOUS_TREND",
                    sweep.sweptLevel()
            );
        }

        MarketTrendService.SwingPoint referenceSwing =
                bullishPreviousTrend
                        ? trend.latestSwingLow()
                        : trend.latestSwingHigh();

        if (referenceSwing == null
                || referenceSwing.price() == null
                || referenceSwing.candleTime() == null) {

            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "NO_CONFIRMED_OPPOSITE_SWING_FOR_SHIFT",
                    sweep.sweptLevel()
            );
        }

        if (!referenceSwing.candleTime().isBefore(sweep.candleTime())) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "REFERENCE_SWING_DOES_NOT_PRECEDE_LIQUIDITY_SWEEP",
                    referenceSwing.price()
            );
        }

        BigDecimal sweptLevel = sweep.sweptLevel();

        /*
         * Bullish sweep:
         * Low breaks below sell-side liquidity.
         * Close reclaims above the level.
         *
         * Bearish sweep:
         * High breaks above buy-side liquidity.
         * Close reclaims below the level.
         */
        boolean genuineSweep;
        boolean reclaimedLevel;

        if ("BULLISH".equals(sweepDirection)) {

            genuineSweep =
                    sweepCandle.getLow().compareTo(sweptLevel) < 0;

            reclaimedLevel =
                    sweepCandle.getClose().compareTo(sweptLevel) > 0;

        } else {

            genuineSweep =
                    sweepCandle.getHigh().compareTo(sweptLevel) > 0;

            reclaimedLevel =
                    sweepCandle.getClose().compareTo(sweptLevel) < 0;
        }

        if (!genuineSweep) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "LIQUIDITY_LEVEL_NOT_GENUINELY_SWEPT",
                    sweptLevel
            );
        }

        if (!reclaimedLevel) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "SWEEP_CANDLE_DID_NOT_RECLAIM_LIQUIDITY_LEVEL",
                    sweptLevel
            );
        }

        /*
         * A bullish previous trend shifts bearish when a later
         * candle closes below the confirmed swing low.
         *
         * A bearish previous trend shifts bullish when a later
         * candle closes above the confirmed swing high.
         *
         * The structural break must also occur within the
         * latest three valid candles.
         */
        MarketPrice confirmingCandle = recentCandles.stream()
                .filter(candle ->
                        candle.getCandleTime().isAfter(sweep.candleTime())
                )
                .filter(candle ->
                        bullishPreviousTrend
                                ? candle.getClose().compareTo(
                                        referenceSwing.price()
                                ) < 0
                                : candle.getClose().compareTo(
                                        referenceSwing.price()
                                ) > 0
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
         * The structural break must remain valid through
         * the latest completed candle.
         */
        boolean breakInvalidated = recentCandles.stream()
                .filter(candle ->
                        candle.getCandleTime().isAfter(
                                confirmingCandle.getCandleTime()
                        )
                )
                .anyMatch(candle ->
                        bullishPreviousTrend
                                ? candle.getClose().compareTo(
                                        referenceSwing.price()
                                ) >= 0
                                : candle.getClose().compareTo(
                                        referenceSwing.price()
                                ) <= 0
                );

        if (breakInvalidated) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "STRUCTURAL_BREAK_INVALIDATED_BY_LATER_CLOSE",
                    referenceSwing.price()
            );
        }

        String shiftDirection =
                bullishPreviousTrend ? "BEARISH" : "BULLISH";

        return result(
                symbol,
                timeframe,
                true,
                shiftDirection,
                "STRUCTURAL_SHIFT_CONFIRMED_AFTER_OPPOSITE_LIQUIDITY_SWEEP_AND_SWING_BREAK",
                referenceSwing.price()
        );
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

    private String normalizeTrendDirection(String direction) {

        if (direction == null || direction.isBlank()) {
            return "NEUTRAL";
        }

        return switch (direction.trim().toUpperCase(Locale.ROOT)) {
            case "BULLISH", "BULLISH_BOS", "UP" -> "BULLISH";
            case "BEARISH", "BEARISH_BOS", "DOWN" -> "BEARISH";
            default -> "NEUTRAL";
        };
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
