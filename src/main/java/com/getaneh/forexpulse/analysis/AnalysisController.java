
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.dto.MultiTimeframeForecastResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@RestController
@RequestMapping("/api/analysis")
public class AnalysisController {

    private final ForexPulseForecastingEngine forecastingEngine;

    public AnalysisController(
            ForexPulseForecastingEngine forecastingEngine) {
        this.forecastingEngine = forecastingEngine;
    }

    /**
     * Detailed price-action analysis endpoint.
     *
     * Unavailable market data is returned explicitly as UNAVAILABLE.
     * It is not converted into a neutral market result.
     */
    @GetMapping
    public ForexPulseForecastingEngine.TimeframeForecast analyze(
            @RequestParam String symbol,
            @RequestParam(defaultValue = "4H") String timeframe) {

        return forecastingEngine.analyzeTimeframeSafely(
                symbol,
                normalizeTimeframe(timeframe)
        );
    }

    /**
     * Compact multi-timeframe forecast.
     *
     * SHORT_TERM = 15M + 4H
     * LONG_TERM  = 1H + 1D
     */
    @GetMapping("/forecast")
    public MultiTimeframeForecastResponse forecast(
            @RequestParam String symbol) {

        return MultiTimeframeForecastResponse.from(
                forecastingEngine.analyze(symbol)
        );
    }

    private String normalizeTimeframe(String timeframe) {

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Timeframe is required."
            );
        }

        String normalized =
                timeframe.trim().toUpperCase(Locale.ROOT);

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
