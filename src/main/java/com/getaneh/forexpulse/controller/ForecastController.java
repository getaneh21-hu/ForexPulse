
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.dto.ForecastResponse;
import com.getaneh.forexpulse.forecasting.ForecastingService;
import com.getaneh.forexpulse.forecasting.MultiTimeframeForecastingService;
import com.getaneh.forexpulse.service.ForecastService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/forecasts")
public class ForecastController {

    private static final String TARGET_SYMBOL = "XAU/USD";

    private static final List<String> ALLOWED_TIMEFRAMES =
            List.of("15M", "1H", "4H", "1D");

    private final ForecastService forecastService;
    private final ForecastingService forecastingService;
    private final MultiTimeframeForecastingService multiTimeframeForecastingService;

    public ForecastController(
            ForecastService forecastService,
            ForecastingService forecastingService,
            MultiTimeframeForecastingService multiTimeframeForecastingService) {

        this.forecastService = forecastService;
        this.forecastingService = forecastingService;
        this.multiTimeframeForecastingService = multiTimeframeForecastingService;
    }

    // Get all forecasts.
    @GetMapping
    public List<ForecastResponse> getAllForecasts() {

        return forecastService.getAllForecasts();
    }

    // Get Gold forecasts.
    @GetMapping("/instrument")
    public List<ForecastResponse> getForecastsByInstrument(
            @RequestParam String symbol) {

        validateGoldSymbol(symbol);

        return forecastService.getForecastsByInstrument(TARGET_SYMBOL);
    }

    // Get latest Gold forecast for a selected timeframe.
    @GetMapping("/latest")
    public ForecastResponse getLatestForecast(
            @RequestParam String symbol,
            @RequestParam(defaultValue = "1D") String timeframe) {

        validateGoldSymbol(symbol);

        String normalizedTimeframe = normalizeTimeframe(timeframe);

        return forecastService.getLatestForecast(
                TARGET_SYMBOL, normalizedTimeframe);
    }

    // Generate a Gold forecast.
    @PostMapping("/generate")
    public ResponseEntity<ForecastResponse> generateForecast(
            @RequestParam String symbol,
            @RequestParam(defaultValue = "1D") String timeframe) {

        validateGoldSymbol(symbol);

        String normalizedTimeframe = normalizeTimeframe(timeframe);

        ForecastResponse forecast =
                forecastingService.generateForecast(
                        TARGET_SYMBOL, normalizedTimeframe);

        return ResponseEntity.status(HttpStatus.CREATED).body(forecast);
    }

    // Get Gold multi-timeframe analysis.
    @GetMapping("/multi-timeframe")
    public MultiTimeframeForecastingService.MultiTimeframeResult
    getMultiTimeframeAnalysis(@RequestParam String symbol) {

        validateGoldSymbol(symbol);

        return multiTimeframeForecastingService.analyze(TARGET_SYMBOL);
    }

    // Get forecast by ID.
    @GetMapping("/{id}")
    public ForecastResponse getForecastById(@PathVariable Long id) {

        return forecastService.getForecastById(id);
    }

    // Delete forecast by ID.
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteForecast(@PathVariable Long id) {

        forecastService.deleteForecast(id);

        return ResponseEntity.noContent().build();
    }

    private void validateGoldSymbol(String symbol) {

        if (symbol == null
                || !TARGET_SYMBOL.equalsIgnoreCase(symbol.trim())) {

            throw new IllegalArgumentException(
                    "Only XAU/USD (Gold) is enabled for current testing.");
        }
    }

    private String normalizeTimeframe(String timeframe) {

        if (timeframe == null) {
            throw new IllegalArgumentException(
                    "Timeframe must be 15M, 1H, 4H, or 1D.");
        }

        String normalized =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!ALLOWED_TIMEFRAMES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "Timeframe must be 15M, 1H, 4H, or 1D.");
        }

        return normalized;
    }
}
