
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
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;

@Service
public class MarketPriceIngestionService {

    private static final String PROVIDER_KEY = "sifting";
    private static final String TIMEFRAME = "15M";
    private static final String API_INTERVAL = "15m";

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

    public int importHistoricalCandles(
            String symbol,
            String start,
            String end) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        validateDateRange(start, end);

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

        SiftingIoBarsResponse response =
                marketDataClient.getHistoricalBars(
                        pair,
                        start,
                        end,
                        API_INTERVAL);

        if (response == null || response.data() == null) {
            throw new IllegalStateException(
                    "SiftingIO returned no candle data.");
        }

        int importedCount = 0;

        for (SiftingIoCandle candle : response.data()) {

            OffsetDateTime candleTime =
                    Instant.ofEpochMilli(candle.t())
                            .atOffset(ZoneOffset.UTC);

            boolean alreadyExists =
                    marketPriceRepository
                            .existsByInstrumentAndDataSourceAndTimeframeAndCandleTime(
                                    instrument,
                                    dataSource,
                                    TIMEFRAME,
                                    candleTime);

            if (alreadyExists) {
                continue;
            }

            validateCandle(candle);

            MarketPrice marketPrice = new MarketPrice();

            marketPrice.setInstrument(instrument);
            marketPrice.setDataSource(dataSource);
            marketPrice.setTimeframe(TIMEFRAME);
            marketPrice.setCandleTime(candleTime);

            marketPrice.setOpen(candle.o());
            marketPrice.setHigh(candle.h());
            marketPrice.setLow(candle.l());
            marketPrice.setClose(candle.c());

            // SiftingIO's v field is not confirmed as traded volume.
            marketPrice.setVolume(null);

            marketPrice.setSourceTimestamp(candleTime);
            marketPrice.setRetrievedAt(
                    OffsetDateTime.now(ZoneOffset.UTC));

            marketPriceRepository.save(marketPrice);

            importedCount++;
        }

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
