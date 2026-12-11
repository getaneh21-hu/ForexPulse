
package com.getaneh.forexpulse.analysis;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Service
@Transactional(readOnly = true)
public class FakeoutDetectionService {

    private final LiquidityAnalysisService liquidityAnalysisService;
    private final MarketTrendService marketTrendService;

    public FakeoutDetectionService(
            LiquidityAnalysisService liquidityAnalysisService,
            MarketTrendService marketTrendService) {

        this.liquidityAnalysisService = liquidityAnalysisService;
        this.marketTrendService = marketTrendService;
    }

    public FakeoutResult analyze(String symbol, String timeframe) {

        LiquidityAnalysisService.LiquidityResult liquidity =
                liquidityAnalysisService.analyze(symbol, timeframe);

        MarketTrendService.TrendResult trend =
                marketTrendService.analyze(symbol, timeframe);

        LiquidityAnalysisService.SweepResult sweep =
                liquidity.latestSweep();

        if (sweep == null
                || sweep.direction()
                == LiquidityAnalysisService.SweepDirection.NONE) {

            return new FakeoutResult(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "NO_LIQUIDITY_SWEEP",
                    null,
                    OffsetDateTime.now()
            );
        }

        String direction = sweep.direction().name();
        String trendDirection = trend.direction();

        String reason = direction.equals("BULLISH")
                ? "SELL_SIDE_LIQUIDITY_SWEPT_AND_PRICE_RECLAIMED_LEVEL"
                : "BUY_SIDE_LIQUIDITY_SWEPT_AND_PRICE_RECLAIMED_LEVEL";

        boolean potentialReversal =
                ("BULLISH".equals(trendDirection)
                        && "BEARISH".equals(direction))
                || ("BEARISH".equals(trendDirection)
                        && "BULLISH".equals(direction));

        if (potentialReversal) {
            reason += "_AGAINST_PREVIOUS_TREND";
        } else {
            reason += "_REVERSAL_NOT_CONFIRMED";
        }

        return new FakeoutResult(
                symbol,
                timeframe,
                true,
                direction,
                reason,
                sweep.sweptLevel(),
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
