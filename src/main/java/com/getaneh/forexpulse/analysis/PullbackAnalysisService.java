
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class PullbackAnalysisService {

    private static final int CANDLE_LIMIT = 40;
    private static final int MINIMUM_CANDLES = 12;
    private static final int RANGE_LOOKBACK = 10;

    private static final BigDecimal LARGE_CANDLE_MULTIPLIER =
            new BigDecimal("2.0");

    private final MarketTrendService marketTrendService;
    private final SupportResistanceService supportResistanceService;

    public PullbackAnalysisService(
            MarketTrendService marketTrendService,
            SupportResistanceService supportResistanceService) {

        this.marketTrendService = marketTrendService;
        this.supportResistanceService = supportResistanceService;
    }

    /**
     * Compatibility entry point.
     * Creates one shared market analysis context.
     */
    public PullbackResult analyze(String symbol, String timeframe) {

        if (symbol == null || timeframe == null) {
            throw new IllegalArgumentException(
                    "Symbol and timeframe are required."
            );
        }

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
     * Analyzes pullbacks using an existing market analysis context.
     *
     * Reuses:
     * - Existing market trend
     * - Existing candles
     * - Existing support/resistance analysis
     *
     * Does not independently retrieve candles.
     */
    public PullbackResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context and trend are required."
            );
        }

        MarketTrendService.TrendResult trend = context.trend();

        String symbol = trend.symbol();
        String timeframe = trend.timeframe();

        BigDecimal latestClose = trend.latestClose();

        if (latestClose == null || trend.latestCandleTime() == null) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "INSUFFICIENT_DATA",
                    null,
                    latestClose
            );
        }

        String direction = trend.direction();

        if (!"BULLISH".equals(direction)
                && !"BEARISH".equals(direction)) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "NO_CLEAR_MARKET_TREND",
                    null,
                    latestClose
            );
        }

        boolean bullish = "BULLISH".equals(direction);

        List<MarketPrice> candlesNewestFirst =
                context.candlesNewestFirst();

        if (candlesNewestFirst == null
                || candlesNewestFirst.size() < MINIMUM_CANDLES) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "INSUFFICIENT_CANDLE_HISTORY",
                    null,
                    latestClose
            );
        }

        /*
         * Preserve the original 40-candle analysis limit.
         * Context candles are newest first.
         */
        int candleCount = Math.min(
                candlesNewestFirst.size(),
                CANDLE_LIMIT
        );

        List<MarketPrice> candles =
                new ArrayList<>(
                        candlesNewestFirst.subList(0, candleCount)
                );

        Collections.reverse(candles);

        if (candles.size() < MINIMUM_CANDLES) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "INSUFFICIENT_CANDLE_HISTORY",
                    null,
                    latestClose
            );
        }

        int lastIndex = candles.size() - 1;

        MarketPrice latestCandle = candles.get(lastIndex);

        /*
         * The latest candle may be the continuation candle,
         * or the retracement may still be in progress.
         */
        boolean latestIsContinuation =
                bullish
                        ? isBullishCandle(latestCandle)
                        : isBearishCandle(latestCandle);

        int pullbackEndIndex =
                latestIsContinuation
                        ? lastIndex - 1
                        : lastIndex;

        if (pullbackEndIndex < 1) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "NO_RETRACEMENT_CANDLES",
                    null,
                    latestClose
            );
        }

        /*
         * Find the latest consecutive sequence of candles
         * moving against the prevailing trend.
         */
        int pullbackStartIndex = pullbackEndIndex;

        while (pullbackStartIndex >= 0) {

            MarketPrice candle =
                    candles.get(pullbackStartIndex);

            boolean opposing =
                    bullish
                            ? isBearishCandle(candle)
                            : isBullishCandle(candle);

            if (!opposing) {
                break;
            }

            pullbackStartIndex--;
        }

        pullbackStartIndex++;

        int pullbackCandleCount =
                pullbackEndIndex - pullbackStartIndex + 1;

        if (pullbackCandleCount < 1
                || pullbackStartIndex < 1) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "NO_CLEAR_OPPOSING_RETRACEMENT",
                    null,
                    latestClose
            );
        }

        /*
         * Confirm that a trend-direction impulse preceded
         * the opposing retracement.
         */
        if (!hasPrecedingTrendImpulse(
                candles,
                pullbackStartIndex,
                bullish)) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "NO_PRECEDING_TREND_IMPULSE",
                    null,
                    latestClose
            );
        }

        /*
         * Require the retracement to take the previous
         * candle's opposing wick extreme.
         */
        if (!hasRetracementWickBreak(
                candles,
                pullbackStartIndex,
                pullbackEndIndex,
                bullish)) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "NO_PREVIOUS_CANDLE_WICK_BREAK",
                    null,
                    latestClose
            );
        }

        /*
         * Reject unusually large candles moving against
         * the prevailing trend.
         */
        if (containsUnusuallyLargeOpposingCandle(
                candles,
                pullbackStartIndex,
                pullbackEndIndex)) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "INVALIDATED_BY_UNUSUALLY_LARGE_OPPOSING_CANDLE",
                    null,
                    latestClose
            );
        }

        /*
         * Reject a retracement that closes beyond the
         * latest confirmed swing against the prevailing trend.
         */
        if (bullish
                && trend.latestSwingLow() != null
                && latestClose.compareTo(
                        trend.latestSwingLow().price()) < 0) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "INVALIDATED_BY_BEARISH_STRUCTURE_BREAK",
                    null,
                    latestClose
            );
        }

        if (!bullish
                && trend.latestSwingHigh() != null
                && latestClose.compareTo(
                        trend.latestSwingHigh().price()) > 0) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "INVALIDATED_BY_BULLISH_STRUCTURE_BREAK",
                    null,
                    latestClose
            );
        }

        /*
         * A bullish pullback must interact with support.
         * A bearish pullback must interact with resistance.
         */
        SupportResistanceService.SupportResistanceResult levels =
                supportResistanceService.analyze(context);

        if (levels == null) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "SUPPORT_RESISTANCE_UNAVAILABLE",
                    null,
                    latestClose
            );
        }

        List<SupportResistanceService.PriceLevel> relevantLevels =
                bullish
                        ? levels.supportLevels()
                        : levels.resistanceLevels();

        SupportResistanceService.PriceLevel selectedLevel =
                findBestIntersectingLevel(
                        relevantLevels,
                        candles,
                        pullbackStartIndex,
                        pullbackEndIndex,
                        bullish
                );

        if (selectedLevel == null) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "RETRACEMENT_WITHOUT_RELEVANT_SUPPORT_RESISTANCE",
                    null,
                    latestClose
            );
        }

        /*
         * The pullback has interacted with a relevant zone,
         * but the latest candle has not resumed the trend.
         *
         * This is a potential pullback, not a confirmed one.
         */
        if (!latestIsContinuation) {
            return result(
                    symbol,
                    timeframe,
                    true,
                    direction,
                    "POTENTIAL_PULLBACK_RETRACEMENT_IN_PROGRESS",
                    selectedLevel,
                    latestClose
            );
        }

        /*
         * Require price to close back beyond the relevant
         * zone in the direction of the prevailing trend.
         *
         * Bullish: close above support's upper boundary.
         * Bearish: close below resistance's lower boundary.
         */
        boolean zoneRejectionConfirmed =
                bullish
                        ? latestClose.compareTo(
                                selectedLevel.upperPrice()) > 0
                        : latestClose.compareTo(
                                selectedLevel.lowerPrice()) < 0;

        if (!zoneRejectionConfirmed) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    direction,
                    "PULLBACK_LEVEL_REJECTION_NOT_CONFIRMED",
                    selectedLevel,
                    latestClose
            );
        }

        /*
         * Require a structural continuation close beyond
         * the previous candle's opposing extreme.
         */
        MarketPrice previousCandle =
                candles.get(lastIndex - 1);

        boolean continuationConfirmed =
                bullish
                        ? latestClose.compareTo(
                                previousCandle.getHigh()) > 0
                        : latestClose.compareTo(
                                previousCandle.getLow()) < 0;

        if (!continuationConfirmed) {
            return result(
                    symbol,
                    timeframe,
                    true,
                    direction,
                    "PULLBACK_VALIDATING_CONTINUATION_NOT_CONFIRMED",
                    selectedLevel,
                    latestClose
            );
        }

        /*
         * Both level rejection and continuation are confirmed.
         */
        return result(
                symbol,
                timeframe,
                true,
                direction,
                bullish
                        ? "CONFIRMED_BULLISH_PULLBACK"
                        : "CONFIRMED_BEARISH_PULLBACK",
                selectedLevel,
                latestClose
        );
    }

    /**
     * Checks for a preceding impulse in the original trend direction.
     */
    private boolean hasPrecedingTrendImpulse(
            List<MarketPrice> candles,
            int pullbackStartIndex,
            boolean bullish) {

        int impulseStart =
                Math.max(0, pullbackStartIndex - 3);

        for (int i = pullbackStartIndex - 1;
             i >= impulseStart;
             i--) {

            MarketPrice candle = candles.get(i);

            if (bullish && isBullishCandle(candle)) {
                return true;
            }

            if (!bullish && isBearishCandle(candle)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks whether the retracement breaks a previous candle's
     * opposing wick extreme.
     */
    private boolean hasRetracementWickBreak(
            List<MarketPrice> candles,
            int startIndex,
            int endIndex,
            boolean bullish) {

        for (int i = startIndex; i <= endIndex; i++) {

            MarketPrice current = candles.get(i);
            MarketPrice previous = candles.get(i - 1);

            if (bullish
                    && current.getLow().compareTo(
                            previous.getLow()) < 0) {

                return true;
            }

            if (!bullish
                    && current.getHigh().compareTo(
                            previous.getHigh()) > 0) {

                return true;
            }
        }

        return false;
    }

    /**
     * Rejects exceptionally large opposing candles.
     */
    private boolean containsUnusuallyLargeOpposingCandle(
            List<MarketPrice> candles,
            int startIndex,
            int endIndex) {

        for (int i = startIndex; i <= endIndex; i++) {

            BigDecimal averageRange =
                    calculateAverageRange(
                            candles,
                            i,
                            RANGE_LOOKBACK
                    );

            if (averageRange == null
                    || averageRange.compareTo(
                            BigDecimal.ZERO) <= 0) {

                continue;
            }

            MarketPrice candle = candles.get(i);

            BigDecimal candleRange =
                    candle.getHigh().subtract(candle.getLow());

            BigDecimal maximumRange =
                    averageRange.multiply(
                            LARGE_CANDLE_MULTIPLIER
                    );

            if (candleRange.compareTo(maximumRange) > 0) {
                return true;
            }
        }

        return false;
    }

    /**
     * Selects the most recent relevant support/resistance interaction.
     *
     * If multiple levels are touched on the same candle,
     * selects the level closest to the retracement extreme.
     */
    private SupportResistanceService.PriceLevel findBestIntersectingLevel(
            List<SupportResistanceService.PriceLevel> levels,
            List<MarketPrice> candles,
            int startIndex,
            int endIndex,
            boolean bullish) {

        if (levels == null || levels.isEmpty()) {
            return null;
        }

        SupportResistanceService.PriceLevel bestLevel = null;

        int bestTouchIndex = -1;

        BigDecimal bestDistance = null;

        BigDecimal retracementExtreme =
                findRetracementExtreme(
                        candles,
                        startIndex,
                        endIndex,
                        bullish
                );

        for (SupportResistanceService.PriceLevel level : levels) {

            if (level == null
                    || level.lowerPrice() == null
                    || level.upperPrice() == null
                    || level.averagePrice() == null) {

                continue;
            }

            if (level.lowerPrice().compareTo(
                    level.upperPrice()) > 0) {

                continue;
            }

            for (int i = startIndex; i <= endIndex; i++) {

                MarketPrice candle = candles.get(i);

                boolean intersects =
                        candle.getLow().compareTo(
                                level.upperPrice()) <= 0
                                && candle.getHigh().compareTo(
                                        level.lowerPrice()) >= 0;

                if (!intersects) {
                    continue;
                }

                BigDecimal distance =
                        level.averagePrice()
                                .subtract(retracementExtreme)
                                .abs();

                boolean moreRecent =
                        i > bestTouchIndex;

                boolean betterTie =
                        i == bestTouchIndex
                                && (bestDistance == null
                                || distance.compareTo(
                                        bestDistance) < 0);

                if (moreRecent || betterTie) {
                    bestLevel = level;
                    bestTouchIndex = i;
                    bestDistance = distance;
                }
            }
        }

        return bestLevel;
    }

    /**
     * Finds the retracement extreme:
     * - Bullish pullback: lowest low.
     * - Bearish pullback: highest high.
     */
    private BigDecimal findRetracementExtreme(
            List<MarketPrice> candles,
            int startIndex,
            int endIndex,
            boolean bullish) {

        BigDecimal extreme = null;

        for (int i = startIndex; i <= endIndex; i++) {

            MarketPrice candle = candles.get(i);

            BigDecimal value =
                    bullish
                            ? candle.getLow()
                            : candle.getHigh();

            if (extreme == null) {
                extreme = value;
                continue;
            }

            if (bullish && value.compareTo(extreme) < 0) {
                extreme = value;
            }

            if (!bullish && value.compareTo(extreme) > 0) {
                extreme = value;
            }
        }

        return extreme;
    }

    /**
     * Calculates average candle range using earlier candles only.
     */
    private BigDecimal calculateAverageRange(
            List<MarketPrice> candles,
            int beforeIndex,
            int lookback) {

        BigDecimal total = BigDecimal.ZERO;

        int count = 0;

        int start = Math.max(0, beforeIndex - lookback);

        for (int i = start; i < beforeIndex; i++) {

            MarketPrice candle = candles.get(i);

            total = total.add(
                    candle.getHigh().subtract(
                            candle.getLow()
                    )
            );

            count++;
        }

        if (count == 0) {
            return null;
        }

        return total.divide(
                BigDecimal.valueOf(count),
                8,
                RoundingMode.HALF_UP
        );
    }

    private boolean isBullishCandle(MarketPrice candle) {
        return candle.getClose().compareTo(
                candle.getOpen()) > 0;
    }

    private boolean isBearishCandle(MarketPrice candle) {
        return candle.getClose().compareTo(
                candle.getOpen()) < 0;
    }

    private PullbackResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            SupportResistanceService.PriceLevel level,
            BigDecimal latestClose) {

        return new PullbackResult(
                symbol,
                timeframe,
                detected,
                direction,
                reason,
                level,
                latestClose,
                OffsetDateTime.now()
        );
    }

    public record PullbackResult(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            SupportResistanceService.PriceLevel level,
            BigDecimal latestClose,
            OffsetDateTime analyzedAt
    ) {}
}
