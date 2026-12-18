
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
public class FakeoutDetectionService {

    private static final int RECENT_CANDLE_WINDOW = 3;

    private final LiquidityAnalysisService liquidityAnalysisService;
    private final MarketTrendService marketTrendService;

    public FakeoutDetectionService(
            LiquidityAnalysisService liquidityAnalysisService,
            MarketTrendService marketTrendService) {

        this.liquidityAnalysisService = liquidityAnalysisService;
        this.marketTrendService = marketTrendService;
    }

    public FakeoutResult analyze(String symbol, String timeframe) {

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

    /**
     * Compatibility method.
     * Calculates liquidity when no shared result is supplied.
     */
    public FakeoutResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        validateContext(context);

        LiquidityAnalysisService.LiquidityResult liquidity =
                liquidityAnalysisService.analyze(context);

        return analyze(context, liquidity);
    }

    /**
     * Reuses liquidity calculated by the forecasting engine.
     * Fakeout detection does not independently calculate liquidity.
     */
    public FakeoutResult analyze(
            MarketTrendService.MarketAnalysisContext context,
            LiquidityAnalysisService.LiquidityResult liquidity) {

        validateContext(context);

        MarketTrendService.TrendResult trend = context.trend();

        String symbol = trend.symbol();
        String timeframe = trend.timeframe();

        if (liquidity == null) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "LIQUIDITY_ANALYSIS_UNAVAILABLE",
                    null
            );
        }

        LiquidityAnalysisService.SweepResult sweep =
                liquidity.latestSweep();

        if (sweep == null
                || sweep.direction() == null
                || sweep.direction()
                == LiquidityAnalysisService.SweepDirection.NONE) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "NO_RECENT_LIQUIDITY_SWEEP",
                    null
            );
        }

        if (sweep.sweptLevel() == null
                || sweep.candleTime() == null) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "LIQUIDITY_SWEEP_MISSING_REFERENCE_DATA",
                    null
            );
        }

        String direction = sweep.direction().name();

        boolean bullish = "BULLISH".equals(direction);
        boolean bearish = "BEARISH".equals(direction);

        if (!bullish && !bearish) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "UNSUPPORTED_LIQUIDITY_SWEEP_DIRECTION",
                    sweep.sweptLevel()
            );
        }

        List<MarketPrice> candles =
                getChronologicalCandles(context);

        if (candles.size() < RECENT_CANDLE_WINDOW) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "INSUFFICIENT_CANDLE_DATA",
                    sweep.sweptLevel()
            );
        }

        // Only the latest three valid candles can produce a fresh fakeout.
        List<MarketPrice> recentCandles =
                getRecentCandles(candles);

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
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "LIQUIDITY_SWEEP_NOT_WITHIN_LAST_3_CANDLES",
                    sweep.sweptLevel()
            );
        }

        BigDecimal level = sweep.sweptLevel();

        /*
         * A genuine bullish fakeout must:
         * 1. Trade below the sell-side liquidity level.
         * 2. Close back above that level.
         *
         * A genuine bearish fakeout must:
         * 1. Trade above the buy-side liquidity level.
         * 2. Close back below that level.
         */
        boolean sweptBeyondLevel = bullish
                ? sweepCandle.getLow().compareTo(level) < 0
                : sweepCandle.getHigh().compareTo(level) > 0;

        if (!sweptBeyondLevel) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "LIQUIDITY_LEVEL_NOT_GENUINELY_SWEPT",
                    level
            );
        }

        boolean reclaimedLevel = bullish
                ? sweepCandle.getClose().compareTo(level) > 0
                : sweepCandle.getClose().compareTo(level) < 0;

        if (!reclaimedLevel) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "SWEEP_DETECTED_BUT_CANDLE_DID_NOT_CLOSE_BACK_INSIDE_LEVEL",
                    level
            );
        }

        /*
         * Only subsequent candles within the recent window
         * can invalidate the current fakeout.
         */
        boolean reclaimInvalidated = recentCandles.stream()
                .filter(candle ->
                        candle.getCandleTime().isAfter(
                                sweep.candleTime()
                        )
                )
                .anyMatch(candle ->
                        bullish
                                ? candle.getClose().compareTo(level) <= 0
                                : candle.getClose().compareTo(level) >= 0
                );

        if (reclaimInvalidated) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "FAKEOUT_RECLAIM_INVALIDATED_BY_LATER_CANDLE_CLOSE",
                    level
            );
        }

        /*
         * Fakeout is supporting price-action evidence.
         * It does not independently produce a BUY or SELL signal.
         * Market Structure and the Forecast Decision Engine
         * remain responsible for the final directional decision.
         */
        String reason = bullish
                ? "BULLISH_FAKEOUT_CONFIRMED_AFTER_SELL_SIDE_SWEEP_AND_RECLAIM"
                : "BEARISH_FAKEOUT_CONFIRMED_AFTER_BUY_SIDE_SWEEP_AND_RECLAIM";

        return result(
                symbol,
                timeframe,
                true,
                direction,
                reason,
                level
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

    private List<MarketPrice> getChronologicalCandles(
            MarketTrendService.MarketAnalysisContext context) {

        if (context.candlesNewestFirst() == null
                || context.candlesNewestFirst().isEmpty()) {
            return List.of();
        }

        List<MarketPrice> candles =
                new ArrayList<>(context.candlesNewestFirst());

        candles.removeIf(candle ->
                !hasValidOhlc(candle)
        );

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

    private FakeoutResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            BigDecimal liquidityLevel) {

        return new FakeoutResult(
                symbol,
                timeframe,
                detected,
                direction,
                reason,
                liquidityLevel,
                OffsetDateTime.now()
        );
    }

    public record FakeoutResult(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            BigDecimal liquidityLevel,
            OffsetDateTime analyzedAt
    ) {}
}
