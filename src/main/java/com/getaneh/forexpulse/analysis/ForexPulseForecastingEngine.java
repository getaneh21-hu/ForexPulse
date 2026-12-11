
package com.getaneh.forexpulse.analysis;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class ForexPulseForecastingEngine {

    private static final Set<String> SUPPORTED_TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

    private final MarketTrendService marketTrendService;
    private final SupportResistanceService supportResistanceService;
    private final LiquidityAnalysisService liquidityAnalysisService;
    private final PullbackAnalysisService pullbackAnalysisService;
    private final FlipDetectionService flipDetectionService;
    private final ShiftDetectionService shiftDetectionService;
    private final FakeoutDetectionService fakeoutDetectionService;

    public ForexPulseForecastingEngine(
            MarketTrendService marketTrendService,
            SupportResistanceService supportResistanceService,
            LiquidityAnalysisService liquidityAnalysisService,
            PullbackAnalysisService pullbackAnalysisService,
            FlipDetectionService flipDetectionService,
            ShiftDetectionService shiftDetectionService,
            FakeoutDetectionService fakeoutDetectionService) {

        this.marketTrendService = marketTrendService;
        this.supportResistanceService = supportResistanceService;
        this.liquidityAnalysisService = liquidityAnalysisService;
        this.pullbackAnalysisService = pullbackAnalysisService;
        this.flipDetectionService = flipDetectionService;
        this.shiftDetectionService = shiftDetectionService;
        this.fakeoutDetectionService = fakeoutDetectionService;
    }

    /**
     * SHORT_TERM = 15M + 4H
     * LONG_TERM  = 1H + 1D
     *
     * Both strategies operate independently.
     */
    public MultiTimeframeForecast analyze(String symbol) {

        String normalizedSymbol = normalizeSymbol(symbol);

        TimeframeForecast fifteenMinute =
                analyzeTimeframe(normalizedSymbol, "15M");

        TimeframeForecast fourHour =
                analyzeTimeframe(normalizedSymbol, "4H");

        TimeframeForecast oneHour =
                analyzeTimeframe(normalizedSymbol, "1H");

        TimeframeForecast oneDay =
                analyzeTimeframe(normalizedSymbol, "1D");

        ForecastPair shortTerm = combine(
                "SHORT_TERM",
                fifteenMinute,
                fourHour
        );

        ForecastPair longTerm = combine(
                "LONG_TERM",
                oneHour,
                oneDay
        );

        return new MultiTimeframeForecast(
                normalizedSymbol,
                shortTerm,
                longTerm,
                OffsetDateTime.now()
        );
    }

    /**
     * Performs price-action analysis for one timeframe.
     *
     * MarketTrendService is the authoritative source
     * for swings, structure, BOS and market direction.
     */
    public TimeframeForecast analyzeTimeframe(
            String symbol,
            String timeframe) {

        String normalizedSymbol = normalizeSymbol(symbol);
        String normalizedTimeframe = normalizeTimeframe(timeframe);

        MarketTrendService.TrendResult trend =
                marketTrendService.analyze(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        SupportResistanceService.SupportResistanceResult supportResistance =
                supportResistanceService.analyze(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        LiquidityAnalysisService.LiquidityResult liquidity =
                liquidityAnalysisService.analyze(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        PullbackAnalysisService.PullbackResult pullback =
                pullbackAnalysisService.analyze(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        FlipDetectionService.FlipResult flip =
                flipDetectionService.analyze(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        ShiftDetectionService.ShiftResult shift =
                shiftDetectionService.analyze(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        FakeoutDetectionService.FakeoutResult fakeout =
                fakeoutDetectionService.analyze(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        String direction = determineDirection(trend);

        return new TimeframeForecast(
                normalizedSymbol,
                normalizedTimeframe,
                direction,
                trend,
                supportResistance,
                liquidity,
                pullback,
                flip,
                shift,
                fakeout,
                OffsetDateTime.now()
        );
    }

    /**
     * Uses MarketTrendService as the single authoritative
     * source of directional bias.
     *
     * Flip, shift and fakeout remain supporting evidence.
     * They cannot independently override market direction.
     */
    private String determineDirection(
            MarketTrendService.TrendResult trend) {

        if (trend == null) {
            return "NEUTRAL";
        }

        return normalizeDirection(trend.direction());
    }

    private String normalizeDirection(String direction) {

        if (direction == null) {
            return "NEUTRAL";
        }

        return switch (direction.trim().toUpperCase(Locale.ROOT)) {
            case "BULLISH", "UP" -> "UP";
            case "BEARISH", "DOWN" -> "DOWN";
            default -> "NEUTRAL";
        };
    }

    private String normalizeSymbol(String symbol) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required."
            );
        }

        return symbol.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeTimeframe(String timeframe) {

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Timeframe is required."
            );
        }

        String normalized =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!SUPPORTED_TIMEFRAMES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "Unsupported timeframe. Use 15M, 1H, 4H, or 1D."
            );
        }

        return normalized;
    }

    /**
     * BUY/SELL requires matching timeframe directions
     * and validated probability >= 75%.
     *
     * Probability remains null until validation exists.
     */
    private ForecastPair combine(
            String strategy,
            TimeframeForecast first,
            TimeframeForecast second) {

        boolean agreement =
                first.predictedDirection().equals(
                        second.predictedDirection()
                )
                && !"NEUTRAL".equals(first.predictedDirection());

        String direction = agreement
                ? first.predictedDirection()
                : "NEUTRAL";

        BigDecimal probability = null;
        boolean probabilityValidated = false;
        String signal = "WAIT";

        String reason = agreement
                ? "TIMEFRAME_DIRECTIONS_AGREE_BUT_PROBABILITY_IS_NOT_VALIDATED"
                : "TIMEFRAME_DIRECTIONS_DO_NOT_AGREE";

        return new ForecastPair(
                strategy,
                first,
                second,
                agreement,
                direction,
                probability,
                signal,
                probabilityValidated,
                reason
        );
    }

    public record TimeframeForecast(
            String symbol,
            String timeframe,
            String predictedDirection,
            MarketTrendService.TrendResult marketTrend,
            SupportResistanceService.SupportResistanceResult supportResistance,
            LiquidityAnalysisService.LiquidityResult liquidity,
            PullbackAnalysisService.PullbackResult pullback,
            FlipDetectionService.FlipResult flip,
            ShiftDetectionService.ShiftResult shift,
            FakeoutDetectionService.FakeoutResult fakeout,
            OffsetDateTime generatedAt
    ) {}

    public record ForecastPair(
            String strategy,
            TimeframeForecast firstTimeframe,
            TimeframeForecast secondTimeframe,
            boolean directionAgreement,
            String predictedDirection,
            BigDecimal probability,
            String signal,
            boolean probabilityValidated,
            String reason
    ) {}

    public record MultiTimeframeForecast(
            String symbol,
            ForecastPair shortTerm,
            ForecastPair longTerm,
            OffsetDateTime generatedAt
    ) {}
}
