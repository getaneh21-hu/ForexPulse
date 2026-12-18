
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class FlipDetectionService {

    private static final int RECENT_CANDLE_WINDOW = 3;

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

    public FlipResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        validateContext(context);

        SupportResistanceService.SupportResistanceResult levels =
                supportResistanceService.analyze(context);

        SupportResistanceService.RoleReversalResult reversals =
                levels == null
                        ? null
                        : supportResistanceService.analyzeRoleReversals(
                                context, levels
                        );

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
            return result(symbol, timeframe, false, "NEUTRAL",
                    "LATEST_CLOSE_UNAVAILABLE", null, null);
        }

        if (levels == null) {
            return result(symbol, timeframe, false, "NEUTRAL",
                    "SUPPORT_RESISTANCE_DATA_UNAVAILABLE",
                    null, latestClose);
        }

        RecentCandleWindow window = getRecentCandleWindow(context);

        if (window == null) {
            return result(symbol, timeframe, false, "NEUTRAL",
                    "INSUFFICIENT_COMPLETED_CANDLES_FOR_FRESH_FLIP",
                    null, latestClose);
        }

        if (reversals == null
                || reversals.reversals() == null
                || reversals.reversals().isEmpty()) {
            return result(symbol, timeframe, false, "NEUTRAL",
                    "NO_FRESH_ROLE_REVERSAL_WITHIN_LAST_3_CANDLES",
                    null, latestClose);
        }

        SupportResistanceService.RoleReversal reversal =
                reversals.reversals().stream()
                        .filter(this::isValidReversal)
                        .filter(item -> isFreshReversal(item, window))
                        .max(Comparator.comparing(
                                SupportResistanceService.RoleReversal::confirmationTime
                        ))
                        .orElse(null);

        if (reversal == null) {
            return result(symbol, timeframe, false, "NEUTRAL",
                    "NO_FRESH_ROLE_REVERSAL_WITHIN_LAST_3_CANDLES",
                    null, latestClose);
        }

        String direction = switch (reversal.direction()) {
            case RESISTANCE_TO_SUPPORT -> "BULLISH";
            case SUPPORT_TO_RESISTANCE -> "BEARISH";
        };

        BigDecimal flippedPrice = reversal.level().averagePrice();

        boolean levelHeld = "BULLISH".equals(direction)
                ? latestClose.compareTo(flippedPrice) > 0
                : latestClose.compareTo(flippedPrice) < 0;

        if (!levelHeld) {
            return result(symbol, timeframe, false, "NEUTRAL",
                    "ROLE_REVERSAL_DETECTED_BUT_LATEST_CLOSE_DID_NOT_HOLD_FLIPPED_LEVEL",
                    reversal.level(), latestClose);
        }

        return result(
                symbol,
                timeframe,
                true,
                direction,
                "ROLE_REVERSAL_CONFIRMED_AND_LATEST_CLOSE_HOLDS_FLIPPED_LEVEL",
                reversal.level(),
                latestClose
        );
    }

    private boolean isValidReversal(
            SupportResistanceService.RoleReversal reversal) {

        return reversal != null
                && reversal.direction() != null
                && reversal.level() != null
                && reversal.level().averagePrice() != null
                && reversal.breakoutTime() != null
                && reversal.retestTime() != null
                && reversal.confirmationTime() != null;
    }

    private boolean isFreshReversal(
            SupportResistanceService.RoleReversal reversal,
            RecentCandleWindow window) {

        OffsetDateTime breakout = reversal.breakoutTime();
        OffsetDateTime retest = reversal.retestTime();
        OffsetDateTime confirmation = reversal.confirmationTime();

        return !breakout.isBefore(window.oldestCandleTime())
                && !retest.isBefore(window.oldestCandleTime())
                && !confirmation.isBefore(window.oldestCandleTime())
                && !breakout.isAfter(retest)
                && !retest.isAfter(confirmation)
                && !confirmation.isAfter(window.latestCandleTime());
    }

    private RecentCandleWindow getRecentCandleWindow(
            MarketTrendService.MarketAnalysisContext context) {

        List<MarketPrice> candles = context.candlesNewestFirst();

        if (candles == null) {
            return null;
        }

        List<OffsetDateTime> candleTimes = candles.stream()
                .filter(candle -> candle != null)
                .map(MarketPrice::getCandleTime)
                .filter(time -> time != null)
                .distinct()
                .sorted(Comparator.reverseOrder())
                .limit(RECENT_CANDLE_WINDOW)
                .toList();

        if (candleTimes.size() < RECENT_CANDLE_WINDOW) {
            return null;
        }

        OffsetDateTime latest = candleTimes.get(0);
        OffsetDateTime oldest = candleTimes.get(
                RECENT_CANDLE_WINDOW - 1
        );

        return new RecentCandleWindow(oldest, latest);
    }

    private void validateContext(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context and trend are required."
            );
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

    private record RecentCandleWindow(
            OffsetDateTime oldestCandleTime,
            OffsetDateTime latestCandleTime
    ) {}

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
