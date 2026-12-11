
package com.getaneh.forexpulse.analysis;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/analysis")
public class AnalysisController {

    private final TechnicalAnalysisService technicalAnalysisService;
    private final ForexPulseForecastingEngine forecastingEngine;

    public AnalysisController(
            TechnicalAnalysisService technicalAnalysisService,
            ForexPulseForecastingEngine forecastingEngine) {

        this.technicalAnalysisService = technicalAnalysisService;
        this.forecastingEngine = forecastingEngine;
    }

    /**
     * Existing technical analysis endpoint.
     * Retained for backward compatibility.
     */
    @GetMapping
    public TechnicalAnalysisService.AnalysisResult analyze(
            @RequestParam String symbol,
            @RequestParam(defaultValue = "4H") String timeframe) {

        String normalizedTimeframe = normalizeTimeframe(timeframe);

        return technicalAnalysisService.analyze(
                symbol,
                normalizedTimeframe
        );
    }

    /**
     * Price-action analysis endpoint.
     *
     * Uses:
     * - Market structure
     * - Support and resistance
     * - Liquidity
     * - Market trend
     * - Pullback
     * - Flip
     * - Shift
     * - Fakeout
     */
    @GetMapping("/price-action")
    public ForexPulseForecastingEngine.TimeframeForecast
    analyzePriceAction(
            @RequestParam String symbol,
            @RequestParam(defaultValue = "4H") String timeframe) {

        String normalizedTimeframe = normalizeTimeframe(timeframe);

        return forecastingEngine.analyzeTimeframe(
                symbol,
                normalizedTimeframe
        );
    }

    /**
     * Multi-timeframe forecasting endpoint.
     *
     * SHORT_TERM = 15M + 4H
     * LONG_TERM  = 1H + 1D
     */
    @GetMapping("/forecast")
    public ForexPulseForecastingEngine.MultiTimeframeForecast
    forecast(@RequestParam String symbol) {

        return forecastingEngine.analyze(symbol);
    }

    private String normalizeTimeframe(String timeframe) {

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
