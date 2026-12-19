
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
    private static final String DERIVED_SOURCE_KEY = "forexpulse_derived";
    private static final String SOURCE_TIMEFRAME = "1H";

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

        // Original SiftingIO candles always have priority.
        for (MarketPrice candle : providerCandles) {

            validateHourlyCandle(candle);

            OffsetDateTime timestamp =
                    candle.getCandleTime()
                            .withOffsetSameInstant(ZoneOffset.UTC);

            hourlyByTime.put(timestamp, candle);
        }

        // Use derived hourly candles only when provider data is absent.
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

        for (OffsetDateTime bucketStart : bucketStarts) {

            OffsetDateTime bucketEnd;

            if ("4H".equals(timeframe)) {
                bucketEnd = bucketStart.plusHours(4);
            } else {
                bucketEnd = getDailySessionEnd(bucketStart);
            }

            // Never aggregate an unfinished candle.
            if (bucketEnd.isAfter(now)) {
                skippedCount++;
                continue;
            }

            MarketPrice first = hourlyByTime.get(bucketStart);

            if (first == null) {
                skippedCount++;
                continue;
            }

            BigDecimal high = first.getHigh();
            BigDecimal low = first.getLow();
            BigDecimal close = null;

            boolean complete = true;

            OffsetDateTime expectedTime = bucketStart;

            while (expectedTime.isBefore(bucketEnd)) {

                MarketPrice hourly = hourlyByTime.get(expectedTime);

                if (hourly == null) {
                    complete = false;
                    break;
                }

                validateHourlyCandle(hourly);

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

            // Find an existing derived candle at this exact timestamp.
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

                // Correct an existing derived candle.
                result.setOpen(first.getOpen());
                result.setHigh(high);
                result.setLow(low);
                result.setClose(close);

                result.setSourceTimestamp(bucketStart);
                result.setRetrievedAt(now);

                marketPriceRepository.save(result);

                updatedCount++;
            }
        }

        int changedCount = insertedCount + updatedCount;

        log.info(
                "Timeframe aggregation completed: symbol={}, timeframe={}, providerSource={}, derivedSource={}, providerHourlyCandles={}, derivedHourlyCandles={}, inserted={}, updated={}, unchanged={}, skipped={}, changedTotal={}",
                symbol,
                timeframe,
                PROVIDER_KEY,
                DERIVED_SOURCE_KEY,
                providerCandles.size(),
                derivedCandles.size(),
                insertedCount,
                updatedCount,
                unchangedCount,
                skippedCount,
                changedCount
        );

        // The scheduler uses this to decide whether to generate forecasts.
        return changedCount;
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
