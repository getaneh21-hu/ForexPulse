
package com.getaneh.forexpulse.analysis;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Locale;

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

    /**
     * Compatibility entry point.
     * Creates one shared market analysis context.
     */
    public FakeoutResult analyze(String symbol, String timeframe) {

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
     * Analyzes potential fakeouts using an existing
     * shared market analysis context.
     */
    public FakeoutResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context and trend are required."
            );
        }

        MarketTrendService.TrendResult trend = context.trend();

        String symbol = trend.symbol();
        String timeframe = trend.timeframe();

        LiquidityAnalysisService.LiquidityResult liquidity =
                liquidityAnalysisService.analyze(context);

        LiquidityAnalysisService.SweepResult sweep =
                liquidity.latestSweep();

        if (sweep == null
                || sweep.direction()
                == LiquidityAnalysisService.SweepDirection.NONE) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "NO_LIQUIDITY_SWEEP",
                    null
            );
        }

        if (sweep.sweptLevel() == null) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "LIQUIDITY_SWEEP_WITHOUT_REFERENCE_LEVEL",
                    null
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

        return result(
                symbol,
                timeframe,
                true,
                direction,
                reason,
                sweep.sweptLevel()
        );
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
