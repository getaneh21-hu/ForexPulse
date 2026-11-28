
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.marketdata.SiftingIoBarsResponse;
import com.getaneh.forexpulse.marketdata.SiftingIoCandle;
import com.getaneh.forexpulse.marketdata.SiftingIoMarketDataClient;
import com.getaneh.forexpulse.repository.DataSourceRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;

@Service
public class MarketPriceIngestionService {

    private static final Logger log =
            LoggerFactory.getLogger(MarketPriceIngestionService.class);

    private static final String PROVIDER_KEY = "siftingio";

    private final SiftingIoMarketDataClient marketDataClient;
    private final InstrumentRepository instrumentRepository;
    private final DataSourceRepository dataSourceRepository;
    private final MarketPriceRepository marketPriceRepository;

    public MarketPriceIngestionService(
            SiftingIoMarketDataClient marketDataClient,
            InstrumentRepository instrumentRepository,
            DataSourceRepository dataSourceRepository,
            MarketPriceRepository marketPriceRepository) {

        this.marketDataClient = marketDataClient;
        this.instrumentRepository = instrumentRepository;
        this.dataSourceRepository = dataSourceRepository;
        this.marketPriceRepository = marketPriceRepository;
    }

    // Preserve the existing 15M method for existing callers.
    public int importHistoricalCandles(
            String symbol,
            String start,
            String end) {

        return importHistoricalCandles(symbol, start, end, "15M");
    }

    // Import candles for a supported provider timeframe.
    public int importHistoricalCandles(
            String symbol,
            String start,
            String end,
            String requestedTimeframe) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        validateDateRange(start, end);

        String timeframe = requestedTimeframe == null
                ? "15M"
                : requestedTimeframe.trim().toUpperCase(Locale.ROOT);

        String apiInterval;

        switch (timeframe) {
            case "15M" -> apiInterval = "15m";
            case "1H" -> apiInterval = "1h";
            default -> throw new IllegalArgumentException(
                    "Unsupported ingestion timeframe: " + timeframe
                            + ". Supported provider timeframes are 15M and 1H.");
        }

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Instrument not found: " + normalizedSymbol));

        if (!Boolean.TRUE.equals(instrument.getActive())) {
            throw new IllegalArgumentException(
                    "Instrument is not active: " + normalizedSymbol);
        }

        DataSource dataSource = dataSourceRepository
                .findByProviderKey(PROVIDER_KEY)
                .orElseThrow(() -> new IllegalStateException(
                        "SiftingIO data source is not registered."));

        String pair = normalizedSymbol.replace("/", "");

        LocalDate requestedStartDate = LocalDate.parse(start);
        LocalDate requestedEndDate = LocalDate.parse(end);

        OffsetDateTime requestedStart =
                requestedStartDate.atStartOfDay()
                        .atOffset(ZoneOffset.UTC);

        OffsetDateTime requestedEndExclusive =
                requestedEndDate.plusDays(1)
                        .atStartOfDay()
                        .atOffset(ZoneOffset.UTC);

        String providerEnd = requestedEndDate.plusDays(1).toString();

        log.info(
                "Requesting historical candles: symbol={}, timeframe={}, requestedStart={}, requestedEnd={}, providerEnd={}, interval={}",
                normalizedSymbol,
                timeframe,
                start,
                end,
                providerEnd,
                apiInterval
        );

        SiftingIoBarsResponse response =
                marketDataClient.getHistoricalBars(
                        pair,
                        start,
                        providerEnd,
                        apiInterval);

        if (response == null || response.data() == null) {
            throw new IllegalStateException(
                    "SiftingIO returned no candle data.");
        }

        int returnedCount = response.data().size();
        int importedCount = 0;
        int skippedCount = 0;
        int outOfRangeCount = 0;

        OffsetDateTime firstCandleTime = null;
        OffsetDateTime lastCandleTime = null;

        for (SiftingIoCandle candle : response.data()) {

            if (candle == null) {
                throw new IllegalStateException(
                        "SiftingIO returned a null candle.");
            }

            OffsetDateTime candleTime =
                    Instant.ofEpochMilli(candle.t())
                            .atOffset(ZoneOffset.UTC);

            if (candleTime.isBefore(requestedStart)
                    || !candleTime.isBefore(requestedEndExclusive)) {

                outOfRangeCount++;
                continue;
            }

            if (firstCandleTime == null
                    || candleTime.isBefore(firstCandleTime)) {
                firstCandleTime = candleTime;
            }

            if (lastCandleTime == null
                    || candleTime.isAfter(lastCandleTime)) {
                lastCandleTime = candleTime;
            }

            boolean alreadyExists =
                    marketPriceRepository
                            .existsByInstrumentAndDataSourceAndTimeframeAndCandleTime(
                                    instrument,
                                    dataSource,
                                    timeframe,
                                    candleTime);

            if (alreadyExists) {
                skippedCount++;
                continue;
            }

            validateCandle(candle);

            MarketPrice marketPrice = new MarketPrice();

            marketPrice.setInstrument(instrument);
            marketPrice.setDataSource(dataSource);
            marketPrice.setTimeframe(timeframe);
            marketPrice.setCandleTime(candleTime);

            marketPrice.setOpen(candle.o());
            marketPrice.setHigh(candle.h());
            marketPrice.setLow(candle.l());
            marketPrice.setClose(candle.c());

            // Provider volume has not been confirmed as traded volume.
            marketPrice.setVolume(null);

            marketPrice.setSourceTimestamp(candleTime);
            marketPrice.setRetrievedAt(
                    OffsetDateTime.now(ZoneOffset.UTC));

            marketPriceRepository.save(marketPrice);

            importedCount++;
        }

        log.info(
                "Historical candle import completed: symbol={}, timeframe={}, requestedStart={}, requestedEnd={}, providerEnd={}, providerReturned={}, firstCandle={}, lastCandle={}, skippedExisting={}, skippedOutOfRange={}, imported={}",
                normalizedSymbol,
                timeframe,
                start,
                end,
                providerEnd,
                returnedCount,
                firstCandleTime,
                lastCandleTime,
                skippedCount,
                outOfRangeCount,
                importedCount
        );

        return importedCount;
    }

    private void validateDateRange(String start, String end) {

        if (start == null || end == null) {
            throw new IllegalArgumentException(
                    "Start date and end date are required.");
        }

        LocalDate startDate;
        LocalDate endDate;

        try {
            startDate = LocalDate.parse(start);
            endDate = LocalDate.parse(end);
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "Dates must use YYYY-MM-DD format.");
        }

        if (startDate.isAfter(endDate)) {
            throw new IllegalArgumentException(
                    "Start date cannot be after end date.");
        }
    }

    private void validateCandle(SiftingIoCandle candle) {

        if (candle.o() == null
                || candle.h() == null
                || candle.l() == null
                || candle.c() == null) {

            throw new IllegalStateException(
                    "SiftingIO returned a candle with missing OHLC values.");
        }

        BigDecimal open = candle.o();
        BigDecimal high = candle.h();
        BigDecimal low = candle.l();
        BigDecimal close = candle.c();

        if (open.signum() <= 0
                || high.signum() <= 0
                || low.signum() <= 0
                || close.signum() <= 0
                || high.compareTo(low) < 0
                || high.compareTo(open) < 0
                || high.compareTo(close) < 0
                || low.compareTo(open) > 0
                || low.compareTo(close) > 0) {

            throw new IllegalStateException(
                    "SiftingIO returned invalid OHLC candle values.");
        }
    }
}
