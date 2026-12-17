
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class PullbackAnalysisService {

    private static final int CANDLE_LIMIT = 40;
    private static final int MINIMUM_CANDLES = 12;
    private static final int RANGE_LOOKBACK = 10;

    // A retracement must remain reasonably close to current price.
    private static final int MAX_PULLBACK_AGE = 8;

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

    public PullbackResult analyze(String symbol, String timeframe) {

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

    /**
     * Compatibility method.
     * Calculates support/resistance when no existing result is supplied.
     */
    public PullbackResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context and trend are required."
            );
        }

        SupportResistanceService.SupportResistanceResult levels =
                supportResistanceService.analyze(context);

        return analyze(context, levels);
    }

    /**
     * Preferred method for the consolidated forecasting engine.
     * Reuses the existing support/resistance result.
     */
    public PullbackResult analyze(
            MarketTrendService.MarketAnalysisContext context,
            SupportResistanceService.SupportResistanceResult levels) {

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
                    symbol, timeframe, false, "NEUTRAL",
                    "INSUFFICIENT_DATA", null, latestClose
            );
        }

        String direction = normalizeTrendDirection(trend.direction());

        if ("NEUTRAL".equals(direction)) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "NO_CLEAR_MARKET_TREND", null, latestClose
            );
        }

        boolean bullish = "BULLISH".equals(direction);

        List<MarketPrice> candles =
                getLatestChronologicalCandles(context);

        if (candles.size() < MINIMUM_CANDLES) {
            return result(
                    symbol, timeframe, false, direction,
                    "INSUFFICIENT_VALID_CANDLES", null, latestClose
            );
        }

        int lastIndex = candles.size() - 1;
        MarketPrice latestCandle = candles.get(lastIndex);

        boolean latestIsContinuation = bullish
                ? isBullishCandle(latestCandle)
                : isBearishCandle(latestCandle);

        /*
         * If the latest candle is already moving with the trend,
         * inspect the retracement immediately before it.
         *
         * A doji is not automatically treated as a continuation
         * or as a reason to terminate the retracement.
         */
        int pullbackEndIndex = latestIsContinuation
                ? lastIndex - 1
                : lastIndex;

        if (pullbackEndIndex < 1) {
            return result(
                    symbol, timeframe, false, direction,
                    "NO_RETRACEMENT_CANDLES", null, latestClose
            );
        }

        int pullbackStartIndex = pullbackEndIndex;
        int opposingCandleCount = 0;

        int earliestAllowedIndex =
                Math.max(0, lastIndex - MAX_PULLBACK_AGE);

        /*
         * Walk backward through opposing candles and dojis.
         * Dojis are allowed inside a retracement sequence,
         * but at least one opposing candle is required.
         */
        while (pullbackStartIndex >= earliestAllowedIndex) {

            MarketPrice candle = candles.get(pullbackStartIndex);

            boolean opposing = bullish
                    ? isBearishCandle(candle)
                    : isBullishCandle(candle);

            boolean doji = isDoji(candle);

            if (!opposing && !doji) {
                break;
            }

            if (opposing) {
                opposingCandleCount++;
            }

            pullbackStartIndex--;
        }

        pullbackStartIndex++;

        int pullbackCandleCount =
                pullbackEndIndex - pullbackStartIndex + 1;

        if (pullbackCandleCount < 1
                || pullbackStartIndex < 1
                || opposingCandleCount == 0) {

            return result(
                    symbol, timeframe, false, direction,
                    "NO_CLEAR_OPPOSING_RETRACEMENT",
                    null, latestClose
            );
        }

        if (lastIndex - pullbackStartIndex > MAX_PULLBACK_AGE) {
            return result(
                    symbol, timeframe, false, direction,
                    "RETRACEMENT_TOO_OLD",
                    null, latestClose
            );
        }

        if (!hasPrecedingTrendImpulse(
                candles, pullbackStartIndex, bullish)) {

            return result(
                    symbol, timeframe, false, direction,
                    "NO_PRECEDING_TREND_IMPULSE",
                    null, latestClose
            );
        }

        if (!hasRetracementWickBreak(
                candles,
                pullbackStartIndex,
                pullbackEndIndex,
                bullish)) {

            return result(
                    symbol, timeframe, false, direction,
                    "NO_PREVIOUS_CANDLE_WICK_BREAK",
                    null, latestClose
            );
        }

        if (containsUnusuallyLargeOpposingCandle(
                candles,
                pullbackStartIndex,
                pullbackEndIndex)) {

            return result(
                    symbol, timeframe, false, direction,
                    "INVALIDATED_BY_UNUSUALLY_LARGE_OPPOSING_CANDLE",
                    null, latestClose
            );
        }

        /*
         * A bullish pullback must not close below the latest
         * confirmed swing low. A bearish pullback must not close
         * above the latest confirmed swing high.
         */
        if (bullish
                && trend.latestSwingLow() != null
                && trend.latestSwingLow().price() != null
                && latestClose.compareTo(
                        trend.latestSwingLow().price()) < 0) {

            return result(
                    symbol, timeframe, false, direction,
                    "INVALIDATED_BY_BEARISH_STRUCTURE_BREAK",
                    null, latestClose
            );
        }

        if (!bullish
                && trend.latestSwingHigh() != null
                && trend.latestSwingHigh().price() != null
                && latestClose.compareTo(
                        trend.latestSwingHigh().price()) > 0) {

            return result(
                    symbol, timeframe, false, direction,
                    "INVALIDATED_BY_BULLISH_STRUCTURE_BREAK",
                    null, latestClose
            );
        }

        if (levels == null) {
            return result(
                    symbol, timeframe, false, direction,
                    "SUPPORT_RESISTANCE_UNAVAILABLE",
                    null, latestClose
            );
        }

        List<SupportResistanceService.PriceLevel> relevantLevels =
                bullish
                        ? levels.supportLevels()
                        : levels.resistanceLevels();

        if (relevantLevels == null || relevantLevels.isEmpty()) {
            return result(
                    symbol, timeframe, false, direction,
                    "NO_RELEVANT_SUPPORT_RESISTANCE_LEVELS",
                    null, latestClose
            );
        }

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
                    symbol, timeframe, false, direction,
                    "RETRACEMENT_WITHOUT_RELEVANT_SUPPORT_RESISTANCE",
                    null, latestClose
            );
        }

        /*
         * A retracement touching a relevant zone is only potential
         * until price closes back beyond the zone.
         */
        boolean zoneRejectionConfirmed = bullish
                ? latestClose.compareTo(
                        selectedLevel.upperPrice()) > 0
                : latestClose.compareTo(
                        selectedLevel.lowerPrice()) < 0;

        if (!zoneRejectionConfirmed) {
            return result(
                    symbol, timeframe, true, direction,
                    "POTENTIAL_PULLBACK_RETRACEMENT_IN_PROGRESS",
                    selectedLevel, latestClose
            );
        }

        if (!latestIsContinuation) {
            return result(
                    symbol, timeframe, true, direction,
                    "PULLBACK_REJECTION_DETECTED_CONTINUATION_PENDING",
                    selectedLevel, latestClose
            );
        }

        /*
         * Require the latest candle to close beyond the previous
         * candle's extreme before classifying continuation.
         */
        MarketPrice previousCandle = candles.get(lastIndex - 1);

        boolean continuationConfirmed = bullish
                ? latestClose.compareTo(
                        previousCandle.getHigh()) > 0
                : latestClose.compareTo(
                        previousCandle.getLow()) < 0;

        if (!continuationConfirmed) {
            return result(
                    symbol, timeframe, true, direction,
                    "PULLBACK_VALIDATING_CONTINUATION_NOT_CONFIRMED",
                    selectedLevel, latestClose
            );
        }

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

    /**
     * Validates, sorts and selects the most recent candles.
     * Does not assume repository ordering.
     */
    private List<MarketPrice> getLatestChronologicalCandles(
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

        if (candles.size() > CANDLE_LIMIT) {
            candles = new ArrayList<>(
                    candles.subList(
                            candles.size() - CANDLE_LIMIT,
                            candles.size()
                    )
            );
        }

        return candles;
    }

    private boolean hasPrecedingTrendImpulse(
            List<MarketPrice> candles,
            int pullbackStartIndex,
            boolean bullish) {

        int impulseStart = Math.max(0, pullbackStartIndex - 3);

        for (int i = pullbackStartIndex - 1;
             i >= impulseStart; i--) {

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

    private boolean hasRetracementWickBreak(
            List<MarketPrice> candles,
            int startIndex,
            int endIndex,
            boolean bullish) {

        for (int i = startIndex; i <= endIndex; i++) {

            MarketPrice current = candles.get(i);
            MarketPrice previous = candles.get(i - 1);

            if (bullish && current.getLow().compareTo(
                    previous.getLow()) < 0) {
                return true;
            }

            if (!bullish && current.getHigh().compareTo(
                    previous.getHigh()) > 0) {
                return true;
            }
        }

        return false;
    }

    private boolean containsUnusuallyLargeOpposingCandle(
            List<MarketPrice> candles,
            int startIndex,
            int endIndex) {

        for (int i = startIndex; i <= endIndex; i++) {

            BigDecimal averageRange =
                    calculateAverageRange(candles, i, RANGE_LOOKBACK);

            if (averageRange == null
                    || averageRange.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            MarketPrice candle = candles.get(i);

            BigDecimal candleRange =
                    candle.getHigh().subtract(candle.getLow());

            BigDecimal maximumRange =
                    averageRange.multiply(LARGE_CANDLE_MULTIPLIER);

            if (candleRange.compareTo(maximumRange) > 0) {
                return true;
            }
        }

        return false;
    }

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
                        candles, startIndex, endIndex, bullish
                );

        if (retracementExtreme == null) {
            return null;
        }

        for (SupportResistanceService.PriceLevel level : levels) {

            if (level == null
                    || level.lowerPrice() == null
                    || level.upperPrice() == null
                    || level.averagePrice() == null
                    || level.lowerPrice().compareTo(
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

                boolean moreRecent = i > bestTouchIndex;

                boolean betterTie = i == bestTouchIndex
                        && (bestDistance == null
                        || distance.compareTo(bestDistance) < 0);

                if (moreRecent || betterTie) {
                    bestLevel = level;
                    bestTouchIndex = i;
                    bestDistance = distance;
                }
            }
        }

        return bestLevel;
    }

    private BigDecimal findRetracementExtreme(
            List<MarketPrice> candles,
            int startIndex,
            int endIndex,
            boolean bullish) {

        BigDecimal extreme = null;

        for (int i = startIndex; i <= endIndex; i++) {

            BigDecimal value = bullish
                    ? candles.get(i).getLow()
                    : candles.get(i).getHigh();

            if (extreme == null
                    || (bullish && value.compareTo(extreme) < 0)
                    || (!bullish && value.compareTo(extreme) > 0)) {
                extreme = value;
            }
        }

        return extreme;
    }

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
                    candle.getHigh().subtract(candle.getLow())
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

    private boolean hasValidOhlc(MarketPrice candle) {

        if (candle == null
                || candle.getCandleTime() == null
                || candle.getOpen() == null
                || candle.getHigh() == null
                || candle.getLow() == null
                || candle.getClose() == null) {
            return false;
        }

        return candle.getHigh().compareTo(candle.getLow()) >= 0
                && candle.getHigh().compareTo(candle.getOpen()) >= 0
                && candle.getHigh().compareTo(candle.getClose()) >= 0
                && candle.getLow().compareTo(candle.getOpen()) <= 0
                && candle.getLow().compareTo(candle.getClose()) <= 0;
    }

    private boolean isBullishCandle(MarketPrice candle) {
        return candle.getClose().compareTo(candle.getOpen()) > 0;
    }

    private boolean isBearishCandle(MarketPrice candle) {
        return candle.getClose().compareTo(candle.getOpen()) < 0;
    }

    private boolean isDoji(MarketPrice candle) {
        return candle.getClose().compareTo(candle.getOpen()) == 0;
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
