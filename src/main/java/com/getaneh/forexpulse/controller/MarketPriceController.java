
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
import java.util.Locale;

@RestController
@RequestMapping("/api/market-prices")
public class MarketPriceController {

    private static final String TARGET_SYMBOL = "XAU/USD";

    private static final List<String> ALLOWED_TIMEFRAMES =
            List.of("15M", "1H", "4H", "1D");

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

    // Get latest 50 Gold candles.
    @GetMapping
    public List<MarketPriceResponse> getAllMarketPrices() {

        return marketPriceService.getAllMarketPriceResponses();
    }

    // Get one Gold candle by ID.
    @GetMapping("/{id}")
    public MarketPriceResponse getMarketPriceById(
            @PathVariable Long id) {

        return marketPriceService.getMarketPriceResponseById(id);
    }

    // Get latest 50 Gold candles.
    @GetMapping("/instrument/{symbol}")
    public List<MarketPriceResponse> getPricesByInstrument(
            @PathVariable String symbol) {

        validateGoldSymbol(symbol);

        return marketPriceService
                .getMarketPriceResponsesByInstrument(symbol);
    }

    // Get latest 50 Gold candles for a selected timeframe.
    // Symbol is a query parameter to avoid encoded slash issues.
    @GetMapping("/instrument/timeframe")
    public List<MarketPriceResponse> getPricesByInstrumentAndTimeframe(
            @RequestParam String symbol,
            @RequestParam String timeframe) {

        validateGoldSymbol(symbol);
        validateTimeframe(timeframe);

        return marketPriceService
                .getMarketPriceResponsesByInstrumentAndTimeframe(
                        TARGET_SYMBOL,
                        timeframe.trim().toUpperCase(Locale.ROOT));
    }

    // Get up to 50 Gold candles within a date range.
    @GetMapping("/instrument/{symbol}/range")
    public List<MarketPriceResponse> getPricesByDateRange(
            @PathVariable String symbol,
            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime from,
            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            OffsetDateTime to) {

        validateGoldSymbol(symbol);

        return marketPriceService
                .getMarketPriceResponsesByDateRange(
                        TARGET_SYMBOL, from, to);
    }

    // Import historical Gold candles.
    @PostMapping("/ingest")
    public ResponseEntity<String> importHistoricalCandles(
            @RequestParam String symbol,
            @RequestParam String start,
            @RequestParam String end,
            @RequestParam(defaultValue = "15M") String timeframe) {

        validateGoldSymbol(symbol);
        validateTimeframe(timeframe);

        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        int importedCount =
                marketPriceIngestionService.importHistoricalCandles(
                        TARGET_SYMBOL,
                        start,
                        end,
                        normalizedTimeframe);

        return ResponseEntity.ok(
                "Successfully imported " + importedCount
                        + " new Gold "
                        + normalizedTimeframe
                        + " candles.");
    }

    // Aggregate Gold candles into 4H and 1D.
    @PostMapping("/aggregate")
    public ResponseEntity<String> aggregateTimeframes(
            @RequestParam String symbol,
            @RequestParam String start,
            @RequestParam String end) {

        validateGoldSymbol(symbol);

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
                        TARGET_SYMBOL, "4H", from, to);

        int dailyCount =
                timeframeAggregationService.aggregate(
                        TARGET_SYMBOL, "1D", from, to);

        return ResponseEntity.ok(
                "Gold aggregation completed."
                        + " New 4H candles: " + fourHourCount
                        + ". New 1D candles: " + dailyCount + ".");
    }

    // Create a Gold market-price record.
    @PostMapping
    public ResponseEntity<MarketPriceResponse> createMarketPrice(
            @Valid @RequestBody MarketPrice marketPrice) {

        if (marketPrice.getInstrument() == null
                || marketPrice.getInstrument().getSymbol() == null) {

            throw new IllegalArgumentException(
                    "Instrument is required.");
        }

        validateGoldSymbol(
                marketPrice.getInstrument().getSymbol());

        MarketPriceResponse created =
                marketPriceService.createMarketPriceResponse(marketPrice);

        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    // Delete market-price record by ID.
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteMarketPrice(
            @PathVariable Long id) {

        marketPriceService.deleteMarketPrice(id);

        return ResponseEntity.noContent().build();
    }

    private void validateGoldSymbol(String symbol) {

        if (symbol == null
                || !TARGET_SYMBOL.equalsIgnoreCase(symbol.trim())) {

            throw new IllegalArgumentException(
                    "Only XAU/USD (Gold) is enabled for current testing.");
        }
    }

    private void validateTimeframe(String timeframe) {

        if (timeframe == null
                || !ALLOWED_TIMEFRAMES.contains(
                        timeframe.trim().toUpperCase(Locale.ROOT))) {

            throw new IllegalArgumentException(
                    "Timeframe must be 15M, 1H, 4H, or 1D.");
        }
    }
}
