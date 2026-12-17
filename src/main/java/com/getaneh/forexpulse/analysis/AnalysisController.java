
package com.getaneh.forexpulse.analysis;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/analysis")
public class AnalysisController {

    private final ForexPulseForecastingEngine forecastingEngine;

    public AnalysisController(
            ForexPulseForecastingEngine forecastingEngine) {
        this.forecastingEngine = forecastingEngine;
    }

    /**
     * Main market analysis endpoint.
     * Uses price action only.
     */
    @GetMapping
    public ForexPulseForecastingEngine.TimeframeForecast analyze(
            @RequestParam String symbol,
            @RequestParam(defaultValue = "4H") String timeframe) {

        return forecastingEngine.analyzeTimeframe(
                symbol,
                normalizeTimeframe(timeframe)
        );
    }

    /**
     * Explicit price-action analysis endpoint.
     */
    @GetMapping("/price-action")
    public ForexPulseForecastingEngine.TimeframeForecast analyzePriceAction(
            @RequestParam String symbol,
            @RequestParam(defaultValue = "4H") String timeframe) {

        return forecastingEngine.analyzeTimeframe(
                symbol,
                normalizeTimeframe(timeframe)
        );
    }

    /**
     * Multi-timeframe analysis:
     * SHORT_TERM = 15M + 4H
     * LONG_TERM  = 1H + 1D
     */
    @GetMapping("/forecast")
    public ForexPulseForecastingEngine.MultiTimeframeForecast forecast(
            @RequestParam String symbol) {

        return forecastingEngine.analyze(symbol);
    }

    private String normalizeTimeframe(String timeframe) {

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Timeframe is required."
            );
        }

        String normalized = timeframe.trim().toUpperCase();

        if (!normalized.equals("15M")
                && !normalized.equals("1H")
                && !normalized.equals("4H")
                && !normalized.equals("1D")) {

            throw new IllegalArgumentException(
                    "Supported timeframes are 15M, 1H, 4H, and 1D."
            );
        }

        return normalized;
    }
}
