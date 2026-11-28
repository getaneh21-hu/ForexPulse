
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.repository.DataSourceRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

@Service
public class TimeframeAggregationService {

    private static final Logger log =
            LoggerFactory.getLogger(TimeframeAggregationService.class);

    private static final String PROVIDER_KEY = "siftingio";
    private static final String SOURCE_TIMEFRAME = "1H";

    // Forex daily sessions begin at 5:00 PM New York time.
    private static final ZoneId DAILY_SESSION_ZONE =
            ZoneId.of("America/New_York");

    private static final LocalTime DAILY_SESSION_START =
            LocalTime.of(17, 0);

    private final InstrumentRepository instrumentRepository;
    private final DataSourceRepository dataSourceRepository;
    private final MarketPriceRepository marketPriceRepository;

    public TimeframeAggregationService(
            InstrumentRepository instrumentRepository,
            DataSourceRepository dataSourceRepository,
            MarketPriceRepository marketPriceRepository) {

        this.instrumentRepository = instrumentRepository;
        this.dataSourceRepository = dataSourceRepository;
        this.marketPriceRepository = marketPriceRepository;
    }

    @Transactional
    public int aggregate(
            String symbol,
            String targetTimeframe,
            OffsetDateTime from,
            OffsetDateTime to) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        if (from == null || to == null || !from.isBefore(to)) {
            throw new IllegalArgumentException(
                    "A valid aggregation date range is required.");
        }

        String timeframe = targetTimeframe == null
                ? ""
                : targetTimeframe.trim().toUpperCase(Locale.ROOT);

        if (!"4H".equals(timeframe) && !"1D".equals(timeframe)) {
            throw new IllegalArgumentException(
                    "Only 4H and 1D aggregation are supported.");
        }

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(symbol.trim())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Instrument not found: " + symbol));

        if (!Boolean.TRUE.equals(instrument.getActive())) {
            throw new IllegalArgumentException(
                    "Instrument is not active: " + symbol);
        }

        DataSource dataSource = dataSourceRepository
                .findByProviderKey(PROVIDER_KEY)
                .orElseThrow(() -> new IllegalStateException(
                        "SiftingIO data source is not registered."));

        OffsetDateTime utcFrom =
                from.withOffsetSameInstant(ZoneOffset.UTC);

        OffsetDateTime utcTo =
                to.withOffsetSameInstant(ZoneOffset.UTC);

        // Retrieve only hourly candles belonging to SiftingIO.
        List<MarketPrice> hourlyCandles =
                marketPriceRepository
                        .findByInstrumentAndDataSourceAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
                                instrument,
                                dataSource,
                                SOURCE_TIMEFRAME,
                                utcFrom,
                                utcTo);

        Map<OffsetDateTime, MarketPrice> hourlyByTime =
                new HashMap<>();

        for (MarketPrice candle : hourlyCandles) {

            OffsetDateTime timestamp =
                    candle.getCandleTime()
                            .withOffsetSameInstant(ZoneOffset.UTC);

            validateHourlyCandle(candle);

            MarketPrice previous =
                    hourlyByTime.put(timestamp, candle);

            if (previous != null) {
                throw new IllegalStateException(
                        "Duplicate SiftingIO 1H candle at " + timestamp);
            }
        }

        // Identify aggregation periods represented by source candles.
        TreeSet<OffsetDateTime> bucketStarts = new TreeSet<>();

        for (OffsetDateTime timestamp : hourlyByTime.keySet()) {

            OffsetDateTime bucketStart;

            if ("4H".equals(timeframe)) {

                // Keep 4H candles aligned to UTC four-hour boundaries.
                int bucketHour = (timestamp.getHour() / 4) * 4;

                bucketStart = timestamp.truncatedTo(ChronoUnit.DAYS)
                        .plusHours(bucketHour);

            } else {

                // Group 1H candles into 5:00 PM New York sessions.
                bucketStart = getDailySessionStart(timestamp);
            }

            bucketStarts.add(bucketStart);
        }

        int importedCount = 0;
        int skippedCount = 0;

        OffsetDateTime now =
                OffsetDateTime.now(ZoneOffset.UTC);

        for (OffsetDateTime bucketStart : bucketStarts) {

            OffsetDateTime bucketEnd;

            if ("4H".equals(timeframe)) {
                bucketEnd = bucketStart.plusHours(4);
            } else {
                bucketEnd = getDailySessionEnd(bucketStart);
            }

            // Do not create unfinished 4H or 1D candles.
            if (bucketEnd.isAfter(now)) {
                skippedCount++;
                continue;
            }

            MarketPrice first =
                    hourlyByTime.get(bucketStart);

            if (first == null) {
                skippedCount++;
                continue;
            }

            BigDecimal high = first.getHigh();
            BigDecimal low = first.getLow();
            BigDecimal close = null;

            boolean complete = true;

            // New York sessions may contain 23, 24 or 25 hours
            // when daylight saving time changes.
            OffsetDateTime expectedTime = bucketStart;

            while (expectedTime.isBefore(bucketEnd)) {

                MarketPrice hourly =
                        hourlyByTime.get(expectedTime);

                if (hourly == null) {
                    complete = false;
                    break;
                }

                if (hourly.getHigh().compareTo(high) > 0) {
                    high = hourly.getHigh();
                }

                if (hourly.getLow().compareTo(low) < 0) {
                    low = hourly.getLow();
                }

                close = hourly.getClose();

                expectedTime = expectedTime.plusHours(1);
            }

            if (!complete || close == null) {
                skippedCount++;
                continue;
            }

            boolean alreadyExists =
                    marketPriceRepository
                            .existsByInstrumentAndDataSourceAndTimeframeAndCandleTime(
                                    instrument,
                                    dataSource,
                                    timeframe,
                                    bucketStart);

            if (alreadyExists) {
                skippedCount++;
                continue;
            }

            MarketPrice result = new MarketPrice();

            result.setInstrument(instrument);
            result.setDataSource(dataSource);
            result.setTimeframe(timeframe);
            result.setCandleTime(bucketStart);

            result.setOpen(first.getOpen());
            result.setHigh(high);
            result.setLow(low);
            result.setClose(close);

            // Provider volume semantics have not been verified.
            result.setVolume(null);

            result.setSourceTimestamp(bucketStart);
            result.setRetrievedAt(now);

            marketPriceRepository.save(result);

            importedCount++;
        }

        log.info(
                "Timeframe aggregation completed: symbol={}, timeframe={}, sourceProvider={}, sourceTimeframe={}, imported={}, skipped={}",
                symbol,
                timeframe,
                PROVIDER_KEY,
                SOURCE_TIMEFRAME,
                importedCount,
                skippedCount
        );

        return importedCount;
    }

    // Return the UTC instant at which the 5:00 PM New York session begins.
    private OffsetDateTime getDailySessionStart(
            OffsetDateTime candleTime) {

        ZonedDateTime newYorkTime =
                candleTime.atZoneSameInstant(DAILY_SESSION_ZONE);

        LocalDate sessionDate =
                newYorkTime.toLocalTime().isBefore(DAILY_SESSION_START)
                        ? newYorkTime.toLocalDate().minusDays(1)
                        : newYorkTime.toLocalDate();

        return sessionDate
                .atTime(DAILY_SESSION_START)
                .atZone(DAILY_SESSION_ZONE)
                .toInstant()
                .atOffset(ZoneOffset.UTC);
    }

    // The next session begins at 5:00 PM on the following New York date.
    private OffsetDateTime getDailySessionEnd(
            OffsetDateTime sessionStartUtc) {

        return sessionStartUtc
                .atZoneSameInstant(DAILY_SESSION_ZONE)
                .plusDays(1)
                .toInstant()
                .atOffset(ZoneOffset.UTC);
    }

    private void validateHourlyCandle(MarketPrice candle) {

        BigDecimal open = candle.getOpen();
        BigDecimal high = candle.getHigh();
        BigDecimal low = candle.getLow();
        BigDecimal close = candle.getClose();

        if (open == null || high == null
                || low == null || close == null) {

            throw new IllegalStateException(
                    "Hourly candle contains missing OHLC values.");
        }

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
                    "Hourly candle contains invalid OHLC values at "
                            + candle.getCandleTime());
        }
    }
}
