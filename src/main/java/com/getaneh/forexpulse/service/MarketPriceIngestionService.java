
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
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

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

    public int importHistoricalCandles(
            String symbol,
            String start,
            String end) {

        return importHistoricalCandlesWithResult(
                symbol, start, end, "15M"
        ).changedCount();
    }

    public int importHistoricalCandles(
            String symbol,
            String start,
            String end,
            String requestedTimeframe) {

        return importHistoricalCandlesWithResult(
                symbol, start, end, requestedTimeframe
        ).changedCount();
    }

    @Transactional
    public MarketDataIngestionResult importHistoricalCandlesWithResult(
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

        String providerEnd =
                requestedEndExclusive.minusSeconds(1).toString();

        log.info(
                "Requesting market candles: symbol={}, assetClass={}, timeframe={}, start={}, end={}, interval={}",
                normalizedSymbol,
                instrument.getAssetClass(),
                timeframe,
                start,
                end,
                apiInterval
        );

        SiftingIoBarsResponse response =
                marketDataClient.getHistoricalBars(
                        pair,
                        instrument.getAssetClass(),
                        start,
                        providerEnd,
                        apiInterval
                );

        if (response == null || response.data() == null) {
            throw new IllegalStateException(
                    "SiftingIO returned no candle data.");
        }

        int returnedCount = response.data().size();
        int insertedCount = 0;
        int updatedCount = 0;
        int unchangedCount = 0;
        int outOfRangeCount = 0;
        int futureCandleCount = 0;
        int duplicateCount = 0;

        OffsetDateTime latestCandleTime = null;
        OffsetDateTime latestChangedCandleTime = null;

        /*
         * Validate and deduplicate the complete provider response
         * before performing any database lookup or save.
         */
        Map<OffsetDateTime, SiftingIoCandle> uniqueCandles =
                new TreeMap<>();

        OffsetDateTime retrievedAt =
                OffsetDateTime.now(ZoneOffset.UTC);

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

            if (candleTime.isAfter(retrievedAt)) {
                futureCandleCount++;
                continue;
            }

            validateCandle(candle);

            SiftingIoCandle existing =
                    uniqueCandles.putIfAbsent(candleTime, candle);

            if (existing != null) {

                if (!sameCandle(existing, candle)) {
                    throw new IllegalStateException(
                            "SiftingIO returned conflicting candles "
                                    + "for the same timestamp. "
                                    + "Symbol=" + normalizedSymbol
                                    + ", timeframe=" + timeframe
                                    + ", candleTime=" + candleTime
                    );
                }

                duplicateCount++;
            }
        }

        /*
         * Save only after the complete response passes validation.
         */
        for (Map.Entry<OffsetDateTime, SiftingIoCandle> entry
                : uniqueCandles.entrySet()) {

            OffsetDateTime candleTime = entry.getKey();
            SiftingIoCandle candle = entry.getValue();

            if (latestCandleTime == null
                    || candleTime.isAfter(latestCandleTime)) {

                latestCandleTime = candleTime;
            }

            MarketPrice marketPrice =
                    marketPriceRepository
                            .findByInstrumentAndDataSourceAndTimeframeAndCandleTime(
                                    instrument,
                                    dataSource,
                                    timeframe,
                                    candleTime)
                            .orElse(null);

            boolean isNew = marketPrice == null;
            boolean hasMarketDataChanged;

            if (isNew) {
                marketPrice = new MarketPrice();
                marketPrice.setInstrument(instrument);
                marketPrice.setDataSource(dataSource);
                marketPrice.setTimeframe(timeframe);
                marketPrice.setCandleTime(candleTime);

                hasMarketDataChanged = true;

            } else {
                hasMarketDataChanged =
                        !sameValue(marketPrice.getOpen(), candle.o())
                        || !sameValue(marketPrice.getHigh(), candle.h())
                        || !sameValue(marketPrice.getLow(), candle.l())
                        || !sameValue(marketPrice.getClose(), candle.c())
                        || !sameNullableValue(
                                marketPrice.getVolume(), candle.v());
            }

            if (hasMarketDataChanged) {

                marketPrice.setOpen(candle.o());
                marketPrice.setHigh(candle.h());
                marketPrice.setLow(candle.l());
                marketPrice.setClose(candle.c());

                // Preserve the volume supplied by SiftingIO.
                marketPrice.setVolume(candle.v());

                marketPrice.setSourceTimestamp(candleTime);

                if (isNew) {
                    insertedCount++;
                } else {
                    updatedCount++;
                }

                if (latestChangedCandleTime == null
                        || candleTime.isAfter(latestChangedCandleTime)) {

                    latestChangedCandleTime = candleTime;
                }

            } else {
                unchangedCount++;
            }

            marketPrice.setRetrievedAt(retrievedAt);
            marketPriceRepository.save(marketPrice);
        }

        MarketDataIngestionResult result =
                new MarketDataIngestionResult(
                        normalizedSymbol,
                        timeframe,
                        returnedCount,
                        insertedCount,
                        updatedCount,
                        unchangedCount,
                        outOfRangeCount,
                        futureCandleCount,
                        latestCandleTime,
                        latestChangedCandleTime
                );

        log.info(
                "Market-data ingestion result: symbol={}, timeframe={}, providerReturned={}, uniqueCandles={}, identicalDuplicates={}, inserted={}, updated={}, unchanged={}, skippedOutOfRange={}, skippedFuture={}, latestCandle={}, latestChangedCandle={}, changedCount={}",
                normalizedSymbol,
                timeframe,
                returnedCount,
                uniqueCandles.size(),
                duplicateCount,
                insertedCount,
                updatedCount,
                unchangedCount,
                outOfRangeCount,
                futureCandleCount,
                latestCandleTime,
                latestChangedCandleTime,
                result.changedCount()
        );

        return result;
    }

    private boolean sameCandle(
            SiftingIoCandle first,
            SiftingIoCandle second) {

        return sameValue(first.o(), second.o())
                && sameValue(first.h(), second.h())
                && sameValue(first.l(), second.l())
                && sameValue(first.c(), second.c())
                && sameNullableValue(first.v(), second.v());
    }

    private boolean sameValue(
            BigDecimal first,
            BigDecimal second) {

        return first != null
                && second != null
                && first.compareTo(second) == 0;
    }

    private boolean sameNullableValue(
            BigDecimal first,
            BigDecimal second) {

        if (first == null || second == null) {
            return first == second;
        }

        return first.compareTo(second) == 0;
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
        } catch (Exception exception) {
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

        if (candle.v() != null && candle.v().signum() < 0) {
            throw new IllegalStateException(
                    "SiftingIO returned negative candle volume.");
        }
    }
}
