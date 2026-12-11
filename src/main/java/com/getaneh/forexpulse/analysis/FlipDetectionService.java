
package com.getaneh.forexpulse.analysis;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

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

        MarketTrendService.TrendResult trend =
                marketTrendService.analyze(symbol, timeframe);

        SupportResistanceService.SupportResistanceResult levels =
                supportResistanceService.analyze(symbol, timeframe);

        BigDecimal close = trend.latestClose();

        if (close == null) {
            return new FlipResult(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "INSUFFICIENT_DATA",
                    null,
                    null,
                    OffsetDateTime.now()
            );
        }

        // Resistance broken upward may become support.
        for (SupportResistanceService.PriceLevel resistance :
                levels.resistanceLevels()) {

            if (close.compareTo(resistance.upperPrice()) > 0) {

                return new FlipResult(
                        symbol,
                        timeframe,
                        true,
                        "BULLISH",
                        "RESISTANCE_BROKEN_POSSIBLE_SUPPORT_FLIP",
                        resistance,
                        close,
                        OffsetDateTime.now()
                );
            }
        }

        // Support broken downward may become resistance.
        for (SupportResistanceService.PriceLevel support :
                levels.supportLevels()) {

            if (close.compareTo(support.lowerPrice()) < 0) {

                return new FlipResult(
                        symbol,
                        timeframe,
                        true,
                        "BEARISH",
                        "SUPPORT_BROKEN_POSSIBLE_RESISTANCE_FLIP",
                        support,
                        close,
                        OffsetDateTime.now()
                );
            }
        }

        return new FlipResult(
                symbol,
                timeframe,
                false,
                "NEUTRAL",
                "NO_FLIP_DETECTED",
                null,
                close,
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
