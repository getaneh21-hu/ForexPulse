
package com.getaneh.forexpulse.analysis;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class FlipDetectionService {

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

        if (reversals == null
                || reversals.reversals() == null
                || reversals.reversals().isEmpty()) {
            return result(symbol, timeframe, false, "NEUTRAL",
                    "NO_CONFIRMED_SUPPORT_RESISTANCE_ROLE_REVERSAL",
                    null, latestClose);
        }

        SupportResistanceService.RoleReversal reversal =
                reversals.reversals().stream()
                        .filter(item ->
                                item != null
                                        && item.direction() != null
                                        && item.level() != null
                                        && item.level().averagePrice() != null
                                        && item.confirmationTime() != null
                        )
                        .max(Comparator.comparing(
                                SupportResistanceService.RoleReversal::confirmationTime
                        ))
                        .orElse(null);

        if (reversal == null) {
            return result(symbol, timeframe, false, "NEUTRAL",
                    "ROLE_REVERSAL_REFERENCE_DATA_UNAVAILABLE",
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
