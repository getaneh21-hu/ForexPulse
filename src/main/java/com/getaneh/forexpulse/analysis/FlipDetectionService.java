
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class FlipDetectionService {

    private static final int MAX_RECENT_CANDLES = 40;

    private final MarketTrendService marketTrendService;
    private final SupportResistanceService supportResistanceService;

    public FlipDetectionService(
            MarketTrendService marketTrendService,
            SupportResistanceService supportResistanceService) {

        this.marketTrendService = marketTrendService;
        this.supportResistanceService = supportResistanceService;
    }

    /**
     * Compatibility entry point.
     * Creates one shared market analysis context.
     */
    public FlipResult analyze(String symbol, String timeframe) {

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        MarketTrendService.MarketAnalysisContext context =
                marketTrendService.analyzeContext(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        return analyze(context);
    }

    /**
     * Detects a possible support/resistance flip.
     *
     * A flip requires:
     * 1. A candle closing beyond the original level.
     * 2. A later candle retesting that level.
     * 3. The retest candle closing on the new side.
     */
    public FlipResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context and trend are required."
            );
        }

        MarketTrendService.TrendResult trend = context.trend();

        String symbol = trend.symbol();
        String timeframe = trend.timeframe();

        BigDecimal close = trend.latestClose();

        if (close == null) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "INSUFFICIENT_DATA",
                    null,
                    null
            );
        }

        SupportResistanceService.SupportResistanceResult levels =
                supportResistanceService.analyze(context);

        if (levels == null) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "SUPPORT_RESISTANCE_DATA_UNAVAILABLE",
                    null,
                    close
            );
        }

        List<MarketPrice> candles = context.candlesNewestFirst();

        if (candles == null || candles.size() < 3) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "INSUFFICIENT_CANDLE_DATA",
                    null,
                    close
            );
        }

        /*
         * Context candles are newest first.
         * Use only a limited recent window and reverse it
         * so the retest sequence is chronological.
         */
        List<MarketPrice> recentCandles =
                candles.stream()
                        .limit(MAX_RECENT_CANDLES)
                        .sorted((a, b) ->
                                a.getCandleTime().compareTo(b.getCandleTime()))
                        .toList();

        /*
         * Resistance broken upward:
         * Find a confirmed close above resistance,
         * followed by a retest and bullish close.
         */
        if (levels.resistanceLevels() != null) {

            for (SupportResistanceService.PriceLevel resistance :
                    levels.resistanceLevels()) {

                if (resistance == null
                        || resistance.upperPrice() == null
                        || resistance.lowerPrice() == null) {
                    continue;
                }

                if (isBullishFlipConfirmed(
                        recentCandles,
                        resistance)) {

                    return result(
                            symbol,
                            timeframe,
                            true,
                            "BULLISH",
                            "RESISTANCE_BROKEN_RETESTED_AND_HELD",
                            resistance,
                            close
                    );
                }
            }
        }

        /*
         * Support broken downward:
         * Find a confirmed close below support,
         * followed by a retest and bearish close.
         */
        if (levels.supportLevels() != null) {

            for (SupportResistanceService.PriceLevel support :
                    levels.supportLevels()) {

                if (support == null
                        || support.upperPrice() == null
                        || support.lowerPrice() == null) {
                    continue;
                }

                if (isBearishFlipConfirmed(
                        recentCandles,
                        support)) {

                    return result(
                            symbol,
                            timeframe,
                            true,
                            "BEARISH",
                            "SUPPORT_BROKEN_RETESTED_AND_REJECTED",
                            support,
                            close
                    );
                }
            }
        }

        return result(
                symbol,
                timeframe,
                false,
                "NEUTRAL",
                "NO_CONFIRMED_BREAK_RETEST_AND_HOLD",
                null,
                close
        );
    }

    private boolean isBullishFlipConfirmed(
            List<MarketPrice> candles,
            SupportResistanceService.PriceLevel resistance) {

        BigDecimal level = resistance.upperPrice();

        /*
         * Search for a break candle followed by a later retest.
         * The break candle must close above the entire zone.
         */
        for (int breakIndex = 0;
             breakIndex < candles.size() - 1;
             breakIndex++) {

            MarketPrice breakCandle = candles.get(breakIndex);

            if (breakCandle.getClose() == null
                    || breakCandle.getClose().compareTo(level) <= 0) {
                continue;
            }

            /*
             * Retest must occur after the breakout candle.
             */
            for (int retestIndex = breakIndex + 1;
                 retestIndex < candles.size();
                 retestIndex++) {

                MarketPrice retest = candles.get(retestIndex);

                if (retest.getLow() == null
                        || retest.getClose() == null) {
                    continue;
                }

                boolean touchedLevel =
                        retest.getLow().compareTo(level) <= 0;

                boolean heldAboveLevel =
                        retest.getClose().compareTo(level) > 0;

                if (touchedLevel && heldAboveLevel) {
                    return retestIndex == candles.size() - 1;
                }
            }
        }

        return false;
    }

    private boolean isBearishFlipConfirmed(
            List<MarketPrice> candles,
            SupportResistanceService.PriceLevel support) {

        BigDecimal level = support.lowerPrice();

        /*
         * Search for a break candle followed by a later retest.
         * The break candle must close below the entire zone.
         */
        for (int breakIndex = 0;
             breakIndex < candles.size() - 1;
             breakIndex++) {

            MarketPrice breakCandle = candles.get(breakIndex);

            if (breakCandle.getClose() == null
                    || breakCandle.getClose().compareTo(level) >= 0) {
                continue;
            }

            /*
             * Retest must occur after the breakdown candle.
             */
            for (int retestIndex = breakIndex + 1;
                 retestIndex < candles.size();
                 retestIndex++) {

                MarketPrice retest = candles.get(retestIndex);

                if (retest.getHigh() == null
                        || retest.getClose() == null) {
                    continue;
                }

                boolean touchedLevel =
                        retest.getHigh().compareTo(level) >= 0;

                boolean rejectedBelowLevel =
                        retest.getClose().compareTo(level) < 0;

                if (touchedLevel && rejectedBelowLevel) {
                    return retestIndex == candles.size() - 1;
                }
            }
        }

        return false;
    }

    private FlipResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            SupportResistanceService.PriceLevel brokenLevel,
            BigDecimal latestClose) {

        return new FlipResult(
                symbol,
                timeframe,
                detected,
                direction,
                reason,
                brokenLevel,
                latestClose,
                OffsetDateTime.now()
        );
    }

    public record FlipResult(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            SupportResistanceService.PriceLevel brokenLevel,
            BigDecimal latestClose,
            OffsetDateTime analyzedAt
    ) {}
}
