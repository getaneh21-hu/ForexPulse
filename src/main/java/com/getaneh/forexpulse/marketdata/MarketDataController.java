
package com.getaneh.forexpulse.marketdata;

import com.getaneh.forexpulse.entity.MarketPrice;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/market-data")
public class MarketDataController {

    private final MarketDataService marketDataService;

    public MarketDataController(MarketDataService marketDataService) {
        this.marketDataService = marketDataService;
    }

    @GetMapping("/{symbol}")
    public ResponseEntity<List<MarketPrice>> getCandles(
            @PathVariable String symbol,
            @RequestParam(defaultValue = "4H") String timeframe) {

        return ResponseEntity.ok(
                marketDataService.getCandles(symbol, timeframe));
    }
}