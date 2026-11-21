
package com.getaneh.forexpulse.forecasting;

import com.getaneh.forexpulse.entity.Forecast;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/forecasting")
public class ForecastingController {

    private final ForecastingService forecastingService;

    public ForecastingController(ForecastingService forecastingService) {
        this.forecastingService = forecastingService;
    }

    @PostMapping("/{symbol}")
    public ResponseEntity<Forecast> generateForecast(
            @PathVariable String symbol,
            @RequestParam(defaultValue = "4H") String timeframe) {

        Forecast forecast =
                forecastingService.generateForecast(symbol, timeframe);

        return ResponseEntity.ok(forecast);
    }
}
