
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.marketdata.MarketSessionService;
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
import java.time.DateTimeException;
import java.time.Duration;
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

    private static final int MAX_MISSING_TIMESTAMPS_IN_ERROR = 10;

    private final SiftingIoMarketDataClient marketDataClient;
    private final InstrumentRepository instrumentRepository;
    private final DataSourceRepository dataSourceRepository;
    private final MarketPriceRepository marketPriceRepository;
    private final MarketSessionService marketSessionService;

    public MarketPriceIngestionService(
            SiftingIoMarketDataClient marketDataClient,
            InstrumentRepository instrumentRepository,
            DataSourceRepository dataSourceRepository,
            MarketPriceRepository marketPriceRepository,
            MarketSessionService marketSessionService) {

        this.marketDataClient = marketDataClient;
        this.instrumentRepository = instrumentRepository;
        this.dataSourceRepository = dataSourceRepository;
        this.marketPriceRepository = marketPriceRepository;
        this.marketSessionService = marketSessionService;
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

        Duration interval;
        String apiInterval;

        switch (timeframe) {
            case "15M" -> {
                interval = Duration.ofMinutes(15);
                apiInterval = "15m";
            }
            case "1H" -> {
                interval = Duration.ofHours(1);
                apiInterval = "1h";
            }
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
                    "SiftingIO returned a null candle response.");
        }

        if (response.data().isEmpty()) {
            throw new IllegalStateException(
                    "SiftingIO returned an empty candle response. "
                            + "Empty historical responses are not accepted. "
                            + "Symbol=" + normalizedSymbol
                            + ", timeframe=" + timeframe
                            + ", start=" + start
                            + ", end=" + end);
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

        Map<OffsetDateTime, SiftingIoCandle> uniqueCandles =
                new TreeMap<>();

        OffsetDateTime retrievedAt =
                OffsetDateTime.now(ZoneOffset.UTC);

        /*
         * Validate and deduplicate the complete provider response
         * before performing any database lookup or save.
         */
        for (SiftingIoCandle candle : response.data()) {

            if (candle == null) {
                throw new IllegalStateException(
                        "SiftingIO returned a null candle.");
            }

            OffsetDateTime candleTime =
                    convertProviderTimestamp(
                            candle.t(),
                            normalizedSymbol,
                            timeframe
                    );

            if (candleTime.isBefore(requestedStart)
                    || !candleTime.isBefore(requestedEndExclusive)) {

                outOfRangeCount++;
                continue;
            }

            validateTimestampAlignment(
                    candleTime,
                    timeframe,
                    normalizedSymbol
            );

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

        if (futureCandleCount > 0) {
            log.warn(
                    "SiftingIO returned future candles; they were skipped. "
                            + "Symbol={}, timeframe={}, skippedFuture={}",
                    normalizedSymbol,
                    timeframe,
                    futureCandleCount
            );
        }

        /*
         * Determine which completed trading intervals should exist.
         * A candle is expected only when its entire interval falls
         * inside an OPEN market session.
         *
         * The market calendar handles weekends, configured holidays,
         * and the daily New York session break.
         */
        int expectedCandleCount = 0;
        int missingCandleCount = 0;
        StringBuilder missingTimestamps = new StringBuilder();

        Instant rangeStart = requestedStart.toInstant();
        Instant rangeEnd = requestedEndExclusive.toInstant();
        Instant now = retrievedAt.toInstant();

        for (Instant expectedTime = rangeStart;
             !expectedTime.plus(interval).isAfter(rangeEnd)
                     && !expectedTime.plus(interval).isAfter(now);
             expectedTime = expectedTime.plus(interval)) {

            Instant intervalEnd = expectedTime.plus(interval);
            Instant lastInstantInInterval =
                    intervalEnd.minusNanos(1);

            boolean openAtStart =
                    marketSessionService.isMarketOpenAt(expectedTime);

            boolean openAtEnd =
                    marketSessionService.isMarketOpenAt(
                            lastInstantInInterval);

            if (!openAtStart || !openAtEnd) {
                continue;
            }

            expectedCandleCount++;

            OffsetDateTime expectedCandleTime =
                    expectedTime.atOffset(ZoneOffset.UTC);

            if (!uniqueCandles.containsKey(expectedCandleTime)) {

                missingCandleCount++;

                if (missingCandleCount
                        <= MAX_MISSING_TIMESTAMPS_IN_ERROR) {

                    if (missingTimestamps.length() > 0) {
                        missingTimestamps.append(", ");
                    }

                    missingTimestamps.append(expectedCandleTime);
                }
            }
        }

        if (missingCandleCount > 0) {
            throw new IllegalStateException(
                    "SiftingIO candle response is incomplete. "
                            + "The entire ingestion batch was rejected. "
                            + "Symbol=" + normalizedSymbol
                            + ", timeframe=" + timeframe
                            + ", expectedCandles=" + expectedCandleCount
                            + ", receivedUniqueCandles=" + uniqueCandles.size()
                            + ", missingCandles=" + missingCandleCount
                            + ", firstMissingTimestamps=["
                            + missingTimestamps + "]"
            );
        }

        if (expectedCandleCount == 0) {
            log.warn(
                    "No completed trading intervals were expected in the "
                            + "requested range. The non-empty provider "
                            + "response passed validation but contained no "
                            + "completed expected candles. "
                            + "Symbol={}, timeframe={}, start={}, end={}",
                    normalizedSymbol,
                    timeframe,
                    start,
                    end
            );
        }

        /*
         * No database lookup or save occurs until the complete
         * provider response has passed validation.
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

                /*
                 * Preserve the provider's raw volume/activity value.
                 * Do not interpret it as consolidated traded gold volume.
                 */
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
                        latestChangedCandleTime,
                        expectedCandleCount
                );

        log.info(
                "Market-data ingestion result: symbol={}, timeframe={}, "
                        + "providerReturned={}, uniqueCandles={}, "
                        + "expectedCandles={}, identicalDuplicates={}, "
                        + "inserted={}, updated={}, unchanged={}, "
                        + "skippedOutOfRange={}, skippedFuture={}, "
                        + "latestCandle={}, latestChangedCandle={}, "
                        + "changedCount={}",
                normalizedSymbol,
                timeframe,
                returnedCount,
                uniqueCandles.size(),
                expectedCandleCount,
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

    private OffsetDateTime convertProviderTimestamp(
            long timestamp,
            String symbol,
            String timeframe) {

        try {
            return Instant.ofEpochMilli(timestamp)
                    .atOffset(ZoneOffset.UTC);

        } catch (DateTimeException | ArithmeticException exception) {
            throw new IllegalStateException(
                    "SiftingIO returned an invalid or out-of-range "
                            + "Unix-millisecond candle timestamp. "
                            + "Symbol=" + symbol
                            + ", timeframe=" + timeframe
                            + ", timestamp=" + timestamp,
                    exception
            );
        }
    }

    private void validateTimestampAlignment(
            OffsetDateTime candleTime,
            String timeframe,
            String symbol) {

        boolean aligned;

        if ("15M".equals(timeframe)) {
            aligned = candleTime.getMinute() % 15 == 0
                    && candleTime.getSecond() == 0
                    && candleTime.getNano() == 0;

        } else {
            aligned = candleTime.getMinute() == 0
                    && candleTime.getSecond() == 0
                    && candleTime.getNano() == 0;
        }

        if (!aligned) {
            throw new IllegalStateException(
                    "SiftingIO returned a candle timestamp that is not "
                            + "aligned to its timeframe boundary. "
                            + "Symbol=" + symbol
                            + ", timeframe=" + timeframe
                            + ", candleTime=" + candleTime
            );
        }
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
                    "Dates must use YYYY-MM-DD format.",
                    exception
            );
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
