package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.dto.MarketPriceResponse;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.service.MarketPriceIngestionService;
import com.getaneh.forexpulse.service.MarketPriceService;
import com.getaneh.forexpulse.service.TimeframeAggregationService;

import jakarta.validation.Valid;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@RestController
@RequestMapping("/api/market-prices")
public class MarketPriceController {

    private final MarketPriceService marketPriceService;
    private final MarketPriceIngestionService marketPriceIngestionService;
    private final TimeframeAggregationService timeframeAggregationService;

    public MarketPriceController(
            MarketPriceService marketPriceService,
            MarketPriceIngestionService marketPriceIngestionService,
            TimeframeAggregationService timeframeAggregationService) {

        this.marketPriceService = marketPriceService;
        this.marketPriceIngestionService = marketPriceIngestionService;
        this.timeframeAggregationService = timeframeAggregationService;
    }

    @GetMapping
    public List<MarketPriceResponse> getAllMarketPrices() {
        return marketPriceService.getAllMarketPriceResponses();
    }

    @GetMapping("/{id}")
    public MarketPriceResponse getMarketPriceById(
            @PathVariable Long id) {
        return marketPriceService.getMarketPriceResponseById(id);
    }

    @GetMapping("/instrument/{symbol}")
    public List<MarketPriceResponse> getPricesByInstrument(
            @PathVariable String symbol) {

        return marketPriceService
                .getMarketPriceResponsesByInstrument(symbol);
    }

    @GetMapping("/instrument/{symbol}/timeframe/{timeframe}")
    public List<MarketPriceResponse> getPricesByInstrumentAndTimeframe(
            @PathVariable String symbol,
            @PathVariable String timeframe) {

        return marketPriceService
                .getMarketPriceResponsesByInstrumentAndTimeframe(
                        symbol, timeframe);
    }

    @GetMapping("/instrument/{symbol}/range")
    public List<MarketPriceResponse> getPricesByDateRange(
            @PathVariable String symbol,
            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to) {

        return marketPriceService
                .getMarketPriceResponsesByDateRange(symbol, from, to);
    }

    @PostMapping("/ingest")
    public ResponseEntity<String> importHistoricalCandles(
            @RequestParam String symbol,
            @RequestParam String start,
            @RequestParam String end,
            @RequestParam(defaultValue = "15M") String timeframe) {

        int importedCount =
                marketPriceIngestionService.importHistoricalCandles(
                        symbol, start, end, timeframe);

        return ResponseEntity.ok(
                "Successfully imported " + importedCount
                        + " new " + timeframe.toUpperCase()
                        + " candles for " + symbol + ".");
    }

    @PostMapping("/aggregate")
    public ResponseEntity<String> aggregateTimeframes(
            @RequestParam String symbol,
            @RequestParam String start,
            @RequestParam String end) {

        LocalDate startDate = LocalDate.parse(start);
        LocalDate endDate = LocalDate.parse(end);

        if (startDate.isAfter(endDate)) {
            throw new IllegalArgumentException(
                    "Start date cannot be after end date.");
        }

        OffsetDateTime from =
                startDate.atStartOfDay().atOffset(ZoneOffset.UTC);

        OffsetDateTime to =
                endDate.plusDays(1)
                        .atStartOfDay()
                        .atOffset(ZoneOffset.UTC)
                        .minusNanos(1);

        int fourHourCount =
                timeframeAggregationService.aggregate(
                        symbol, "4H", from, to);

        int dailyCount =
                timeframeAggregationService.aggregate(
                        symbol, "1D", from, to);

        return ResponseEntity.ok(
                "Aggregation completed for " + symbol
                        + ". New 4H candles: " + fourHourCount
                        + ". New 1D candles: " + dailyCount + ".");
    }

    @PostMapping
    public ResponseEntity<MarketPriceResponse> createMarketPrice(
            @Valid @RequestBody MarketPrice marketPrice) {

        MarketPriceResponse created =
                marketPriceService.createMarketPriceResponse(marketPrice);

        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteMarketPrice(
            @PathVariable Long id) {

        marketPriceService.deleteMarketPrice(id);

        return ResponseEntity.noContent().build();
    }
}