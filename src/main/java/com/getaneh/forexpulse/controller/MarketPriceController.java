
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.service.MarketPriceIngestionService;
import com.getaneh.forexpulse.service.MarketPriceService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/market-prices")
public class MarketPriceController {

    private final MarketPriceService marketPriceService;
    private final MarketPriceIngestionService marketPriceIngestionService;

    public MarketPriceController(
            MarketPriceService marketPriceService,
            MarketPriceIngestionService marketPriceIngestionService) {

        this.marketPriceService = marketPriceService;
        this.marketPriceIngestionService = marketPriceIngestionService;
    }

    // Get all market prices
    @GetMapping
    public List<MarketPrice> getAllMarketPrices() {
        return marketPriceService.getAllMarketPrices();
    }

    // Get one market price by ID
    @GetMapping("/{id}")
    public MarketPrice getMarketPriceById(@PathVariable Long id) {
        return marketPriceService.getMarketPriceById(id);
    }

    // Get prices for a currency pair
    @GetMapping("/instrument/{symbol}")
    public List<MarketPrice> getPricesByInstrument(
            @PathVariable String symbol) {

        return marketPriceService.getPricesByInstrument(symbol);
    }

    // Get prices by currency pair and timeframe
    @GetMapping("/instrument/{symbol}/timeframe/{timeframe}")
    public List<MarketPrice> getPricesByInstrumentAndTimeframe(
            @PathVariable String symbol,
            @PathVariable String timeframe) {

        return marketPriceService.getPricesByInstrumentAndTimeframe(
                symbol, timeframe);
    }

    // Get prices within a date range
    @GetMapping("/instrument/{symbol}/range")
    public List<MarketPrice> getPricesByDateRange(
            @PathVariable String symbol,
            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to) {

        return marketPriceService.getPricesByDateRange(
                symbol, from, to);
    }

   // Import historical 15-minute candles from SiftingIO
@PostMapping("/ingest")
public ResponseEntity<String> importHistoricalCandles(
        @RequestParam String symbol,
        @RequestParam String start,
        @RequestParam String end) {

    int importedCount =
            marketPriceIngestionService.importHistoricalCandles(
                    symbol, start, end);

    return ResponseEntity.ok(
            "Successfully imported " + importedCount
                    + " new candles for " + symbol + ".");
}



    // Add a market price record manually
    @PostMapping
    public ResponseEntity<MarketPrice> createMarketPrice(
            @Valid @RequestBody MarketPrice marketPrice) {

        MarketPrice created =
                marketPriceService.createMarketPrice(marketPrice);

        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    // Delete a market price record
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteMarketPrice(
            @PathVariable Long id) {

        marketPriceService.deleteMarketPrice(id);

        return ResponseEntity.noContent().build();
    }
}
