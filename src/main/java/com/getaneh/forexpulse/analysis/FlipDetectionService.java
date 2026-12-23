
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
public class FlipDetectionService {

    private static final String STRATEGY_ID =
            "SUPPORT_RESISTANCE_ROLE_REVERSAL";

    private static final String STRATEGY_NAME =
            "ForexPulse Support and Resistance Role Reversal";

    private static final BigDecimal CONFIRMED_CONFIDENCE =
            new BigDecimal("50.00");

    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final MarketTrendService marketTrendService;
    private final SupportResistanceService supportResistanceService;

    public FlipDetectionService(
            MarketTrendService marketTrendService,
            SupportResistanceService supportResistanceService) {

        this.marketTrendService = marketTrendService;
        this.supportResistanceService = supportResistanceService;
    }

    public FlipResult analyze(String symbol, String timeframe) {

        if (symbol == null || symbol.isBlank()
                || timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Symbol and timeframe are required.");
        }

        MarketTrendService.MarketAnalysisContext context =
                marketTrendService.analyzeContext(
                        symbol.trim().toUpperCase(Locale.ROOT),
                        timeframe.trim().toUpperCase(Locale.ROOT));

        return analyze(context);
    }

    public FlipResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        validateContext(context);

        SupportResistanceService.SupportResistanceResult levels =
                supportResistanceService.analyze(context);

        SupportResistanceService.RoleReversalResult reversals =
                levels == null
                        ? null
                        : supportResistanceService.analyzeRoleReversals(
                                context, levels);

        return analyze(context, levels, reversals);
    }

    public FlipResult analyze(
            MarketTrendService.MarketAnalysisContext context,
            SupportResistanceService.SupportResistanceResult levels,
            SupportResistanceService.RoleReversalResult reversals) {

        validateContext(context);

        MarketTrendService.TrendResult trend = context.trend();

        String symbol = trend.symbol();
        String timeframe = trend.timeframe();
        BigDecimal latestClose = trend.latestClose();

        if (latestClose == null) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "LATEST_CLOSE_UNAVAILABLE", null, null);
        }

        if (levels == null) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "SUPPORT_RESISTANCE_DATA_UNAVAILABLE",
                    null, latestClose);
        }

        List<MarketPrice> candles = chronologicalCandles(context);

        CandleTimeRange candleRange = getCandleTimeRange(candles);

        if (candleRange == null) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "NO_VALID_CANDLE_HISTORY_FOR_FLIP",
                    null, latestClose);
        }

        if (reversals == null
                || reversals.reversals() == null
                || reversals.reversals().isEmpty()) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "NO_VALID_ROLE_REVERSAL_IN_AVAILABLE_CANDLE_HISTORY",
                    null, latestClose);
        }

        /*
         * Evaluate every reversal independently.
         *
         * A newer invalidated reversal must not prevent an older,
         * independently valid reversal at another level from being used.
         */
        List<SupportResistanceService.RoleReversal> validReversals =
                reversals.reversals().stream()
                        .filter(this::isValidReversal)
                        .filter(item ->
                                isValidWithinCandleHistory(item, candleRange))
                        .filter(item ->
                                !isInvalidatedAfterConfirmation(
                                        candles, item))
                        .filter(item ->
                                latestCloseHoldsLevel(item, latestClose))
                        .toList();

        SupportResistanceService.RoleReversal reversal =
                validReversals.stream()
                        .max(Comparator.comparing(
                                SupportResistanceService.RoleReversal
                                        ::confirmationTime))
                        .orElse(null);

        if (reversal == null) {

            boolean hasHistoricalReversal =
                    reversals.reversals().stream()
                            .filter(this::isValidReversal)
                            .anyMatch(item ->
                                    isValidWithinCandleHistory(
                                            item, candleRange));

            if (hasHistoricalReversal) {

                boolean hasUninvalidatedReversal =
                        reversals.reversals().stream()
                                .filter(this::isValidReversal)
                                .filter(item ->
                                        isValidWithinCandleHistory(
                                                item, candleRange))
                                .anyMatch(item ->
                                        !isInvalidatedAfterConfirmation(
                                                candles, item));

                if (!hasUninvalidatedReversal) {
                    return result(
                            symbol, timeframe, false, "NEUTRAL",
                            "ROLE_REVERSAL_INVALIDATED_BY_LATER_CLOSE_THROUGH_FLIPPED_LEVEL",
                            null, latestClose);
                }

                return result(
                        symbol, timeframe, false, "NEUTRAL",
                        "ROLE_REVERSAL_DETECTED_BUT_LATEST_CLOSE_DID_NOT_HOLD_FLIPPED_LEVEL",
                        null, latestClose);
            }

            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "NO_VALID_ROLE_REVERSAL_IN_AVAILABLE_CANDLE_HISTORY",
                    null, latestClose);
        }

        String direction =
                reversal.direction()
                        == SupportResistanceService.RoleReversalDirection
                        .RESISTANCE_TO_SUPPORT
                        ? "BULLISH"
                        : "BEARISH";

        return result(
                symbol,
                timeframe,
                true,
                direction,
                "ROLE_REVERSAL_CONFIRMED_AND_LATEST_CLOSE_HOLDS_FLIPPED_LEVEL",
                reversal.level(),
                latestClose,
                reversal.confirmationTime());
    }

    private boolean latestCloseHoldsLevel(
            SupportResistanceService.RoleReversal reversal,
            BigDecimal latestClose) {

        BigDecimal flippedPrice =
                reversal.level().averagePrice();

        if (reversal.direction()
                == SupportResistanceService.RoleReversalDirection
                .RESISTANCE_TO_SUPPORT) {

            return latestClose.compareTo(flippedPrice) > 0;
        }

        return latestClose.compareTo(flippedPrice) < 0;
    }

    private boolean isInvalidatedAfterConfirmation(
            List<MarketPrice> candles,
            SupportResistanceService.RoleReversal reversal) {

        BigDecimal flippedPrice =
                reversal.level().averagePrice();

        for (MarketPrice candle : candles) {

            if (!candle.getCandleTime()
                    .isAfter(reversal.confirmationTime())) {
                continue;
            }

            BigDecimal close = candle.getClose();

            if (reversal.direction()
                    == SupportResistanceService.RoleReversalDirection
                    .RESISTANCE_TO_SUPPORT) {

                if (close.compareTo(flippedPrice) <= 0) {
                    return true;
                }

            } else {

                if (close.compareTo(flippedPrice) >= 0) {
                    return true;
                }
            }
        }

        return false;
    }

    private boolean isValidReversal(
            SupportResistanceService.RoleReversal reversal) {

        if (reversal == null
                || reversal.direction() == null
                || reversal.level() == null
                || reversal.level().averagePrice() == null
                || reversal.breakoutTime() == null
                || reversal.retestTime() == null
                || reversal.confirmationTime() == null
                || reversal.level().averagePrice().signum() <= 0) {
            return false;
        }

        if (reversal.direction()
                == SupportResistanceService.RoleReversalDirection
                .RESISTANCE_TO_SUPPORT) {

            return reversal.level().type()
                    == SupportResistanceService.LevelType.RESISTANCE;
        }

        return reversal.level().type()
                == SupportResistanceService.LevelType.SUPPORT;
    }

    private boolean isValidWithinCandleHistory(
            SupportResistanceService.RoleReversal reversal,
            CandleTimeRange range) {

        OffsetDateTime breakout = reversal.breakoutTime();
        OffsetDateTime retest = reversal.retestTime();
        OffsetDateTime confirmation = reversal.confirmationTime();

        return !breakout.isBefore(range.oldest())
                && !retest.isBefore(range.oldest())
                && !confirmation.isBefore(range.oldest())
                && !breakout.isAfter(retest)
                && !retest.isAfter(confirmation)
                && !confirmation.isAfter(range.latest())
                && breakout.isBefore(retest);
    }

    private List<MarketPrice> chronologicalCandles(
            MarketTrendService.MarketAnalysisContext context) {

        if (context.candlesNewestFirst() == null) {
            return List.of();
        }

        List<MarketPrice> candles =
                new ArrayList<>(context.candlesNewestFirst());

        candles.removeIf(candle -> !hasValidOhlc(candle));

        candles.sort(Comparator.comparing(
                MarketPrice::getCandleTime));

        return candles;
    }

    private boolean hasValidOhlc(MarketPrice candle) {

        return candle != null
                && candle.getCandleTime() != null
                && candle.getOpen() != null
                && candle.getHigh() != null
                && candle.getLow() != null
                && candle.getClose() != null
                && candle.getHigh().compareTo(candle.getLow()) >= 0
                && candle.getHigh().compareTo(candle.getOpen()) >= 0
                && candle.getHigh().compareTo(candle.getClose()) >= 0
                && candle.getLow().compareTo(candle.getOpen()) <= 0
                && candle.getLow().compareTo(candle.getClose()) <= 0;
    }

    private CandleTimeRange getCandleTimeRange(
            List<MarketPrice> candles) {

        if (candles == null || candles.isEmpty()) {
            return null;
        }

        return new CandleTimeRange(
                candles.get(0).getCandleTime(),
                candles.get(candles.size() - 1).getCandleTime());
    }

    private void validateContext(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context and trend are required.");
        }
    }

    private FlipResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            SupportResistanceService.PriceLevel brokenLevel,
            BigDecimal latestClose) {

        return result(
                symbol, timeframe, detected, direction, reason,
                brokenLevel, latestClose, null);
    }

    private FlipResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            SupportResistanceService.PriceLevel brokenLevel,
            BigDecimal latestClose,
            OffsetDateTime confirmationTime) {

        return new FlipResult(
                symbol,
                timeframe,
                detected,
                direction,
                reason,
                brokenLevel,
                latestClose,
                confirmationTime,
                OffsetDateTime.now(),
                detected ? CONFIRMED_CONFIDENCE : ZERO);
    }

    private record CandleTimeRange(
            OffsetDateTime oldest,
            OffsetDateTime latest) {
    }

    public record FlipResult(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            String strategyId,
            String strategyName,
            SupportResistanceService.PriceLevel brokenLevel,
            BigDecimal latestClose,
            OffsetDateTime confirmationTime,
            OffsetDateTime analyzedAt,
            BigDecimal confidenceScore) {

        /*
         * Compatibility constructor for the previous canonical
         * result signature.
         */
        public FlipResult(
                String symbol,
                String timeframe,
                boolean detected,
                String direction,
                String reason,
                SupportResistanceService.PriceLevel brokenLevel,
                BigDecimal latestClose,
                OffsetDateTime confirmationTime,
                OffsetDateTime analyzedAt,
                BigDecimal confidenceScore) {

            this(
                    symbol,
                    timeframe,
                    detected,
                    direction,
                    reason,
                    STRATEGY_ID,
                    STRATEGY_NAME,
                    brokenLevel,
                    latestClose,
                    confirmationTime,
                    analyzedAt,
                    confidenceScore);
        }

        public FlipResult(
                String symbol,
                String timeframe,
                boolean detected,
                String direction,
                String reason,
                SupportResistanceService.PriceLevel brokenLevel,
                BigDecimal latestClose,
                OffsetDateTime analyzedAt) {

            this(
                    symbol, timeframe, detected, direction, reason,
                    STRATEGY_ID, STRATEGY_NAME,
                    brokenLevel, latestClose, null, analyzedAt,
                    detected ? CONFIRMED_CONFIDENCE : ZERO);
        }

        public FlipResult(
                String symbol,
                String timeframe,
                boolean detected,
                String direction,
                String reason,
                SupportResistanceService.PriceLevel brokenLevel,
                BigDecimal latestClose,
                OffsetDateTime analyzedAt,
                BigDecimal confidenceScore) {

            this(
                    symbol, timeframe, detected, direction, reason,
                    STRATEGY_ID, STRATEGY_NAME,
                    brokenLevel, latestClose, null, analyzedAt,
                    confidenceScore);
        }
    }
}
