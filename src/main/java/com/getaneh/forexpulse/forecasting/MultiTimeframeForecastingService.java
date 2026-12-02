
package com.getaneh.forexpulse.forecasting;

import com.getaneh.forexpulse.analysis.TechnicalAnalysisService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class MultiTimeframeForecastingService {

    private static final BigDecimal REQUIRED_PROBABILITY =
            new BigDecimal("75.00");

    private final TechnicalAnalysisService analysisService;

    public MultiTimeframeForecastingService(
            TechnicalAnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    public MultiTimeframeResult analyze(String symbol) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        String normalizedSymbol = symbol.trim().toUpperCase();

        // Short-term strategy: 15M + 4H
        var analysis15M =
                analysisService.analyze(normalizedSymbol, "15M");

        var analysis4H =
                analysisService.analyze(normalizedSymbol, "4H");

        StrategyResult shortTerm = evaluatePair(
                "SHORT_TERM",
                "15M",
                analysis15M.trend(),
                "4H",
                analysis4H.trend()
        );

        // Longer-term strategy: 1H + 1D
        var analysis1H =
                analysisService.analyze(normalizedSymbol, "1H");

        var analysis1D =
                analysisService.analyze(normalizedSymbol, "1D");

        StrategyResult longTerm = evaluatePair(
                "LONG_TERM",
                "1H",
                analysis1H.trend(),
                "1D",
                analysis1D.trend()
        );

        return new MultiTimeframeResult(
                normalizedSymbol,
                shortTerm,
                longTerm
        );
    }

    private StrategyResult evaluatePair(
            String strategy,
            String firstTimeframe,
            String firstTrend,
            String secondTimeframe,
            String secondTrend) {

        String firstDirection = normalizeDirection(firstTrend);
        String secondDirection = normalizeDirection(secondTrend);

        boolean agreement =
                firstDirection.equals(secondDirection)
                        && !firstDirection.equals("NEUTRAL");

        String direction = agreement
                ? firstDirection
                : "NEUTRAL";

        // Probability is not calibrated yet.
        BigDecimal probability = null;

        // Never create BUY or SELL without validated probability.
        String signal = determineSignal(direction, probability);

        return new StrategyResult(
                strategy,
                firstTimeframe,
                firstDirection,
                secondTimeframe,
                secondDirection,
                agreement,
                direction,
                probability,
                signal
        );
    }

    private String normalizeDirection(String trend) {

        if ("BULLISH".equalsIgnoreCase(trend)) {
            return "UP";
        }

        if ("BEARISH".equalsIgnoreCase(trend)) {
            return "DOWN";
        }

        return "NEUTRAL";
    }

    private String determineSignal(
            String direction,
            BigDecimal probability) {

        if (probability == null
                || probability.compareTo(REQUIRED_PROBABILITY) <= 0) {
            return "WAIT";
        }

        if ("UP".equals(direction)) {
            return "BUY";
        }

        if ("DOWN".equals(direction)) {
            return "SELL";
        }

        return "WAIT";
    }

    public record StrategyResult(
            String strategy,
            String firstTimeframe,
            String firstDirection,
            String secondTimeframe,
            String secondDirection,
            boolean agreement,
            String direction,
            BigDecimal probability,
            String signal
    ) {}

    public record MultiTimeframeResult(
            String symbol,
            StrategyResult shortTerm,
            StrategyResult longTerm
    ) {}
}
