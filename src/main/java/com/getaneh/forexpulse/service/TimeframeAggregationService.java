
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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
    private static final String DERIVED_SOURCE_KEY = "forexpulse_derived";
    private static final String SOURCE_TIMEFRAME = "1H";

    private static final ZoneId MARKET_ZONE =
            ZoneId.of("America/New_York");

    private static final LocalTime DAILY_SESSION_START =
            LocalTime.of(17, 0);

    private static final LocalTime SUNDAY_MARKET_OPEN =
            LocalTime.of(18, 0);

    private static final LocalTime FRIDAY_MARKET_CLOSE =
            LocalTime.of(17, 0);

    private static final LocalTime DAILY_BREAK_START =
            LocalTime.of(17, 0);

    private static final LocalTime DAILY_BREAK_END =
            LocalTime.of(18, 0);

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

    /**
     * Existing method retained for controller compatibility.
     */
    @Transactional
    public int aggregate(
            String symbol,
            String targetTimeframe,
            OffsetDateTime from,
            OffsetDateTime to) {

        return aggregateWithResult(
                symbol,
                targetTimeframe,
                from,
                to
        ).changedCount();
    }

    /**
     * Performs aggregation and returns detailed information
     * for the automatic market-data scheduler.
     */
    @Transactional
    public AggregationResult aggregateWithResult(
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

        DataSource providerSource = dataSourceRepository
                .findByProviderKey(PROVIDER_KEY)
                .orElseThrow(() -> new IllegalStateException(
                        "SiftingIO data source is not registered."));

        DataSource derivedSource = dataSourceRepository
                .findByProviderKey(DERIVED_SOURCE_KEY)
                .orElseThrow(() -> new IllegalStateException(
                        "ForexPulse derived data source is not registered."));

        OffsetDateTime utcFrom =
                from.withOffsetSameInstant(ZoneOffset.UTC);

        OffsetDateTime utcTo =
                to.withOffsetSameInstant(ZoneOffset.UTC);

        List<MarketPrice> providerCandles =
                marketPriceRepository
                        .findByInstrumentAndDataSourceAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
                                instrument,
                                providerSource,
                                SOURCE_TIMEFRAME,
                                utcFrom,
                                utcTo);

        List<MarketPrice> derivedCandles =
                marketPriceRepository
                        .findByInstrumentAndDataSourceAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
                                instrument,
                                derivedSource,
                                SOURCE_TIMEFRAME,
                                utcFrom,
                                utcTo);

        Map<OffsetDateTime, MarketPrice> hourlyByTime =
                new HashMap<>();

        // Original provider candles always have priority.
        for (MarketPrice candle : providerCandles) {

            validateHourlyCandle(candle);

            OffsetDateTime timestamp =
                    candle.getCandleTime()
                            .withOffsetSameInstant(ZoneOffset.UTC);

            hourlyByTime.put(timestamp, candle);
        }

        // Derived hourly candles are fallbacks only.
        for (MarketPrice candle : derivedCandles) {

            validateHourlyCandle(candle);

            OffsetDateTime timestamp =
                    candle.getCandleTime()
                            .withOffsetSameInstant(ZoneOffset.UTC);

            hourlyByTime.putIfAbsent(timestamp, candle);
        }

        TreeSet<OffsetDateTime> bucketStarts = new TreeSet<>();

        for (OffsetDateTime timestamp : hourlyByTime.keySet()) {

            OffsetDateTime bucketStart;

            if ("4H".equals(timeframe)) {

                int bucketHour = (timestamp.getHour() / 4) * 4;

                bucketStart = timestamp.truncatedTo(ChronoUnit.DAYS)
                        .plusHours(bucketHour);

            } else {

                bucketStart = getDailySessionStart(timestamp);
            }

            bucketStarts.add(bucketStart);
        }

        int insertedCount = 0;
        int updatedCount = 0;
        int unchangedCount = 0;
        int skippedCount = 0;

        OffsetDateTime now =
                OffsetDateTime.now(ZoneOffset.UTC);

        OffsetDateTime latestCompletedBucketTime = null;
        OffsetDateTime latestChangedBucketTime = null;

        for (OffsetDateTime bucketStart : bucketStarts) {

            OffsetDateTime bucketEnd =
                    "4H".equals(timeframe)
                            ? bucketStart.plusHours(4)
                            : getDailySessionEnd(bucketStart);

            // Ignore unfinished buckets.
            if (bucketEnd.isAfter(now)) {
                skippedCount++;
                continue;
            }

            /*
             * Track the latest elapsed bucket before checking
             * completeness. A newer incomplete bucket must not
             * make an older correction look like the latest change.
             */
            if (latestCompletedBucketTime == null
                    || bucketStart.isAfter(latestCompletedBucketTime)) {

                latestCompletedBucketTime = bucketStart;
            }

            List<OffsetDateTime> expectedMarketHours =
                    getExpectedMarketHours(bucketStart, bucketEnd);

            if (expectedMarketHours.isEmpty()) {
                skippedCount++;
                continue;
            }

            MarketPrice first = null;
            BigDecimal high = null;
            BigDecimal low = null;
            BigDecimal close = null;

            boolean complete = true;

            for (OffsetDateTime expectedTime : expectedMarketHours) {

                MarketPrice hourly = hourlyByTime.get(expectedTime);

                if (hourly == null) {
                    complete = false;
                    break;
                }

                validateHourlyCandle(hourly);

                if (first == null) {

                    first = hourly;
                    high = hourly.getHigh();
                    low = hourly.getLow();

                } else {

                    if (hourly.getHigh().compareTo(high) > 0) {
                        high = hourly.getHigh();
                    }

                    if (hourly.getLow().compareTo(low) < 0) {
                        low = hourly.getLow();
                    }
                }

                close = hourly.getClose();
            }

            if (!complete || first == null || close == null) {
                skippedCount++;
                continue;
            }

            List<MarketPrice> existingCandles =
                    marketPriceRepository
                            .findByInstrumentAndDataSourceAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
                                    instrument,
                                    derivedSource,
                                    timeframe,
                                    bucketStart,
                                    bucketStart
                            );

            MarketPrice result;

            if (existingCandles.isEmpty()) {

                result = new MarketPrice();

                result.setInstrument(instrument);
                result.setDataSource(derivedSource);
                result.setTimeframe(timeframe);
                result.setCandleTime(bucketStart);

                result.setOpen(first.getOpen());
                result.setHigh(high);
                result.setLow(low);
                result.setClose(close);

                result.setVolume(null);
                result.setSourceTimestamp(bucketStart);
                result.setRetrievedAt(now);

                marketPriceRepository.save(result);

                insertedCount++;

                latestChangedBucketTime = getLaterBucket(
                        latestChangedBucketTime,
                        bucketStart
                );

            } else {

                result = existingCandles.get(0);

                boolean changed = hasOhlcChanges(
                        result,
                        first.getOpen(),
                        high,
                        low,
                        close
                );

                if (!changed) {
                    unchangedCount++;
                    continue;
                }

                result.setOpen(first.getOpen());
                result.setHigh(high);
                result.setLow(low);
                result.setClose(close);

                result.setSourceTimestamp(bucketStart);
                result.setRetrievedAt(now);

                marketPriceRepository.save(result);

                updatedCount++;

                latestChangedBucketTime = getLaterBucket(
                        latestChangedBucketTime,
                        bucketStart
                );
            }
        }

        AggregationResult result = new AggregationResult(
                symbol,
                timeframe,
                insertedCount,
                updatedCount,
                unchangedCount,
                skippedCount,
                latestCompletedBucketTime,
                latestChangedBucketTime
        );

        log.info(
                "Timeframe aggregation completed: symbol={}, timeframe={}, providerHourlyCandles={}, derivedHourlyCandles={}, inserted={}, updated={}, unchanged={}, skipped={}, latestCompletedBucket={}, latestChangedBucket={}, changedTotal={}",
                symbol,
                timeframe,
                providerCandles.size(),
                derivedCandles.size(),
                insertedCount,
                updatedCount,
                unchangedCount,
                skippedCount,
                latestCompletedBucketTime,
                latestChangedBucketTime,
                result.changedCount()
        );

        return result;
    }

    private OffsetDateTime getLaterBucket(
            OffsetDateTime current,
            OffsetDateTime candidate) {

        if (current == null || candidate.isAfter(current)) {
            return candidate;
        }

        return current;
    }

    /**
     * Returns hourly candle opening times expected inside this bucket.
     */
    private List<OffsetDateTime> getExpectedMarketHours(
            OffsetDateTime bucketStart,
            OffsetDateTime bucketEnd) {

        List<OffsetDateTime> expected = new ArrayList<>();

        OffsetDateTime current =
                bucketStart.withOffsetSameInstant(ZoneOffset.UTC);

        while (current.isBefore(bucketEnd)) {

            if (isMarketOpenForHourlyCandle(current)) {
                expected.add(current);
            }

            current = current.plusHours(1);
        }

        return expected;
    }

    /**
     * Forex trading schedule:
     * Sunday opens at 18:00 New York time.
     * Monday-Thursday close daily from 17:00 to 18:00.
     * Friday closes at 17:00.
     * Saturday is closed.
     */
    private boolean isMarketOpenForHourlyCandle(
            OffsetDateTime candleTime) {

        ZonedDateTime marketTime =
                candleTime.atZoneSameInstant(MARKET_ZONE);

        DayOfWeek day = marketTime.getDayOfWeek();
        LocalTime time = marketTime.toLocalTime();

        if (day == DayOfWeek.SATURDAY) {
            return false;
        }

        if (day == DayOfWeek.SUNDAY) {
            return !time.isBefore(SUNDAY_MARKET_OPEN);
        }

        if (day == DayOfWeek.FRIDAY) {
            return time.isBefore(FRIDAY_MARKET_CLOSE);
        }

        return time.isBefore(DAILY_BREAK_START)
                || !time.isBefore(DAILY_BREAK_END);
    }

    private boolean hasOhlcChanges(
            MarketPrice existing,
            BigDecimal open,
            BigDecimal high,
            BigDecimal low,
            BigDecimal close) {

        return !sameValue(existing.getOpen(), open)
                || !sameValue(existing.getHigh(), high)
                || !sameValue(existing.getLow(), low)
                || !sameValue(existing.getClose(), close);
    }

    private boolean sameValue(
            BigDecimal first,
            BigDecimal second) {

        return first != null
                && second != null
                && first.compareTo(second) == 0;
    }

    /**
     * A daily Forex session starts at 17:00 New York time.
     */
    private OffsetDateTime getDailySessionStart(
            OffsetDateTime candleTime) {

        ZonedDateTime newYorkTime =
                candleTime.atZoneSameInstant(MARKET_ZONE);

        LocalDate sessionDate =
                newYorkTime.toLocalTime().isBefore(DAILY_SESSION_START)
                        ? newYorkTime.toLocalDate().minusDays(1)
                        : newYorkTime.toLocalDate();

        return sessionDate
                .atTime(DAILY_SESSION_START)
                .atZone(MARKET_ZONE)
                .toInstant()
                .atOffset(ZoneOffset.UTC);
    }

    /**
     * Uses New York calendar days to handle daylight-saving changes.
     */
    private OffsetDateTime getDailySessionEnd(
            OffsetDateTime sessionStartUtc) {

        return sessionStartUtc
                .atZoneSameInstant(MARKET_ZONE)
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

    /**
     * Detailed aggregation result.
     * Kept inside this service: no additional Java file is required.
     */
    public record AggregationResult(
            String symbol,
            String timeframe,
            int inserted,
            int updated,
            int unchanged,
            int skipped,
            OffsetDateTime latestCompletedBucketTime,
            OffsetDateTime latestChangedBucketTime
    ) {

        public int changedCount() {
            return inserted + updated;
        }

        public boolean hasChanges() {
            return changedCount() > 0;
        }

        public boolean latestCompletedBucketChanged() {

            return latestCompletedBucketTime != null
                    && latestChangedBucketTime != null
                    && latestCompletedBucketTime.isEqual(
                            latestChangedBucketTime
                    );
        }
    }
}
