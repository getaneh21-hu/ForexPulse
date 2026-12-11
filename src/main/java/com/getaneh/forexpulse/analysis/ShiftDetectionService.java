
package com.getaneh.forexpulse.analysis;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Service
@Transactional(readOnly = true)
public class ShiftDetectionService {

    private final MarketTrendService marketTrendService;
    private final LiquidityAnalysisService liquidityAnalysisService;

    public ShiftDetectionService(
            MarketTrendService marketTrendService,
            LiquidityAnalysisService liquidityAnalysisService) {

        this.marketTrendService = marketTrendService;
        this.liquidityAnalysisService = liquidityAnalysisService;
    }

    public ShiftResult analyze(String symbol, String timeframe) {

        MarketTrendService.TrendResult trend =
                marketTrendService.analyze(symbol, timeframe);

        LiquidityAnalysisService.LiquidityResult liquidity =
                liquidityAnalysisService.analyze(symbol, timeframe);

        LiquidityAnalysisService.SweepResult sweep =
                liquidity.latestSweep();

        if (sweep == null
                || sweep.direction()
                == LiquidityAnalysisService.SweepDirection.NONE) {

            return new ShiftResult(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "NO_LIQUIDITY_SWEEP",
                    null,
                    OffsetDateTime.now()
            );
        }

        String trendDirection = trend.direction();

        if (!"BULLISH".equals(trendDirection)
                && !"BEARISH".equals(trendDirection)) {

            return new ShiftResult(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "NO_CLEAR_PREVIOUS_TREND",
                    sweep.sweptLevel(),
                    OffsetDateTime.now()
            );
        }

        String sweepDirection = sweep.direction().name();

        boolean opposite =
                ("BULLISH".equals(trendDirection)
                        && "BEARISH".equals(sweepDirection))
                || ("BEARISH".equals(trendDirection)
                        && "BULLISH".equals(sweepDirection));

        if (!opposite) {
            return new ShiftResult(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "SWEEP_NOT_AGAINST_PREVIOUS_TREND",
                    sweep.sweptLevel(),
                    OffsetDateTime.now()
            );
        }

        return new ShiftResult(
                symbol,
                timeframe,
                true,
                sweepDirection,
                "POTENTIAL_MARKET_SHIFT_AFTER_OPPOSITE_LIQUIDITY_SWEEP",
                sweep.sweptLevel(),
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
