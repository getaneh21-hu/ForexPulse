package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.dto.ForecastResponse;
import com.getaneh.forexpulse.forecasting.ForecastingService;
import com.getaneh.forexpulse.forecasting.MultiTimeframeForecastingService;
import com.getaneh.forexpulse.service.ForecastService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/forecasts")
public class ForecastController {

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

    @GetMapping
    public List<ForecastResponse> getAllForecasts() {
        return forecastService.getAllForecasts();
    }

    @GetMapping("/instrument/{symbol}")
    public List<ForecastResponse> getForecastsByInstrument(
            @PathVariable String symbol) {
        return forecastService.getForecastsByInstrument(symbol);
    }

    @GetMapping("/latest/{symbol}")
    public ForecastResponse getLatestForecast(
            @PathVariable String symbol,
            @RequestParam(defaultValue = "1D") String timeframe) {
        return forecastService.getLatestForecast(symbol, timeframe);
    }

    @PostMapping("/generate")
    public ResponseEntity<ForecastResponse> generateForecast(
            @RequestParam String symbol,
            @RequestParam(defaultValue = "1D") String timeframe) {

        ForecastResponse forecast =
                forecastingService.generateForecast(symbol, timeframe);

        return ResponseEntity.status(HttpStatus.CREATED).body(forecast);
    }

    @GetMapping("/multi-timeframe")
    public MultiTimeframeForecastingService.MultiTimeframeResult
    getMultiTimeframeAnalysis(@RequestParam String symbol) {

        return multiTimeframeForecastingService.analyze(symbol);
    }

    @GetMapping("/{id}")
    public ForecastResponse getForecastById(@PathVariable Long id) {
        return forecastService.getForecastById(id);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteForecast(@PathVariable Long id) {
        forecastService.deleteForecast(id);
        return ResponseEntity.noContent().build();
    }
}