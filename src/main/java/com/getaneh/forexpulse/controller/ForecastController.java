
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.entity.Forecast;
import com.getaneh.forexpulse.service.ForecastService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/forecasts")
public class ForecastController {

    private final ForecastService forecastService;

    public ForecastController(ForecastService forecastService) {
        this.forecastService = forecastService;
    }

    // Get all forecasts
    @GetMapping
    public List<Forecast> getAllForecasts() {
        return forecastService.getAllForecasts();
    }

    // Get forecasts for a currency pair
    @GetMapping("/instrument/{symbol}")
    public List<Forecast> getForecastsByInstrument(
            @PathVariable String symbol) {
        return forecastService.getForecastsByInstrument(symbol);
    }

    // Get latest forecast for a currency pair and timeframe
    @GetMapping("/latest/{symbol}")
    public Forecast getLatestForecast(
            @PathVariable String symbol,
            @RequestParam(defaultValue = "1D") String timeframe) {
        return forecastService.getLatestForecast(symbol, timeframe);
    }

    // Generate a new forecast using the forecasting engine
    @PostMapping("/generate")
    public ResponseEntity<Forecast> generateForecast(
            @RequestParam String symbol,
            @RequestParam(defaultValue = "1D") String timeframe) {

        Forecast forecast =
                forecastService.generateForecast(symbol, timeframe);

        return ResponseEntity.status(HttpStatus.CREATED).body(forecast);
    }

    // Delete an invalid forecast
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteForecast(@PathVariable Long id) {

        forecastService.deleteForecast(id);

        return ResponseEntity.noContent().build();
    }
}
