
package com.getaneh.forexpulse.forecasting;

import com.getaneh.forexpulse.analysis.ForexPulseForecastingEngine;
import com.getaneh.forexpulse.dto.ForecastResponse;
import com.getaneh.forexpulse.entity.Forecast;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.repository.ForecastRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Set;

@Service
public class ForecastingService {

    private static final String SUPPORTED_SYMBOL = "XAU/USD";

    private static final Set<String> TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

    private static final Set<String> DIRECTIONS =
            Set.of("UP", "DOWN", "NEUTRAL");

    private static final ZoneId NEW_YORK_ZONE =
            ZoneId.of("America/New_York");

    private static final LocalTime DAILY_SESSION_CLOSE =
            LocalTime.of(17, 0);

    private static final LocalTime DAILY_MARKET_REOPEN =
            LocalTime.of(18, 0);

    private static final BigDecimal MINIMUM_DECISION_CONFIDENCE =
            new BigDecimal("50.0000");

    private static final long FIFTEEN_MINUTES = 15 * 60L;
    private static final long ONE_HOUR = 60 * 60L;
    private static final long FOUR_HOURS = 4 * 60 * 60L;

    private static final int MAX_BOUNDARY_SEARCH_STEPS = 7 * 24 * 4;

    private final ForexPulseForecastingEngine forecastingEngine;
    private final InstrumentRepository instrumentRepository;
    private final ForecastRepository forecastRepository;

    public ForecastingService(
            ForexPulseForecastingEngine forecastingEngine,
            InstrumentRepository instrumentRepository,
            ForecastRepository forecastRepository) {

        this.forecastingEngine = forecastingEngine;
        this.instrumentRepository = instrumentRepository;
        this.forecastRepository = forecastRepository;
    }

    @Transactional
    public ForecastResponse generateForecast(
            String symbol,
            String timeframe) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Symbol is required.");
        }

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException("Timeframe is required.");
        }

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!SUPPORTED_SYMBOL.equals(normalizedSymbol)) {
            throw new IllegalArgumentException(
                    "ForexPulse currently supports XAU/USD only.");
        }

        if (!TIMEFRAMES.contains(normalizedTimeframe)) {
            throw new IllegalArgumentException(
                    "Timeframe must be 15M, 1H, 4H, or 1D.");
        }

        OffsetDateTime generatedAt =
                OffsetDateTime.now(ZoneOffset.UTC);

        if (!isMarketOpenAt(generatedAt)) {
            throw new IllegalStateException(
                    "XAU/USD market is currently closed. "
                    + "Forecast generation will resume when the market reopens.");
        }

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Instrument not found: " + normalizedSymbol));

        OffsetDateTime targetTime =
                calculateTargetTime(
                        generatedAt,
                        normalizedTimeframe
                );

        if (alreadyGenerated(
                instrument,
                normalizedTimeframe,
                generatedAt,
                targetTime)) {

            Forecast existingForecast =
                    forecastRepository
                            .findFirstByInstrumentAndTimeframeOrderByGeneratedAtDesc(
                                    instrument,
                                    normalizedTimeframe
                            )
                            .orElseThrow();

            return ForecastResponse.from(existingForecast);
        }

        ForexPulseForecastingEngine.TimeframeForecast analysis =
                forecastingEngine.analyzeTimeframe(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        if (analysis == null
                || analysis.marketTrend() == null
                || analysis.marketTrend().latestClose() == null) {

            throw new IllegalStateException(
                    "Price-action analysis did not return a valid market price.");
        }

        BigDecimal currentPrice =
                analysis.marketTrend().latestClose();

        if (currentPrice.signum() <= 0) {
            throw new IllegalStateException(
                    "Market analysis returned an invalid reference price.");
        }

        String direction = analysis.predictedDirection();

        if (direction == null || direction.isBlank()) {
            direction = "NEUTRAL";
        }

        direction = direction.trim().toUpperCase(Locale.ROOT);

        if (!DIRECTIONS.contains(direction)) {
            direction = "NEUTRAL";
        }

        // This is heuristic strategy confidence, not win probability.
        BigDecimal confidenceScore =
                analysis.confidencePercentage();

        if (confidenceScore == null
                || confidenceScore.compareTo(BigDecimal.ZERO) < 0
                || confidenceScore.compareTo(new BigDecimal("100")) > 0) {

            confidenceScore = BigDecimal.ZERO;
        }

        // Individual confirmed strategies can make their own decisions.
        // A minimum confidence of 50% is required.
        String signal = determineIndividualSignal(
                direction,
                confidenceScore
        );

        // No validated price-target model exists yet.
        BigDecimal predictedPrice = null;

        Forecast forecast = new Forecast();

        forecast.setInstrument(instrument);
        forecast.setTimeframe(normalizedTimeframe);

        forecast.setReferencePrice(currentPrice);
        forecast.setPredictedPrice(predictedPrice);
        forecast.setPredictedDirection(direction);

        // Persist heuristic confidence.
        forecast.setConfidenceScore(confidenceScore);

        // Persist individual strategy decision.
        forecast.setSignal(signal);

        forecast.setModelName("ForexPulse Price Action");
        forecast.setModelVersion("2.1");

        forecast.setGeneratedAt(generatedAt);
        forecast.setTargetTime(targetTime);

        Forecast savedForecast =
                forecastRepository.save(forecast);

        return ForecastResponse.from(savedForecast);
    }

    private String determineIndividualSignal(
            String direction,
            BigDecimal confidenceScore) {

        if (confidenceScore.compareTo(
                MINIMUM_DECISION_CONFIDENCE) < 0) {

            return "WAIT";
        }

        return switch (direction) {
            case "UP" -> "BUY";
            case "DOWN" -> "SELL";
            default -> "WAIT";
        };
    }

    private boolean alreadyGenerated(
            Instrument instrument,
            String timeframe,
            OffsetDateTime generatedAt,
            OffsetDateTime targetTime) {

        if ("1D".equals(timeframe)) {

            return forecastRepository
                    .findFirstByInstrumentAndTimeframeOrderByGeneratedAtDesc(
                            instrument,
                            timeframe
                    )
                    .map(existing ->
                            targetTime.equals(existing.getTargetTime()))
                    .orElse(false);
        }

        long intervalSeconds =
                getGenerationIntervalSeconds(timeframe);

        long epochSeconds = generatedAt.toEpochSecond();

        long slotStartSeconds =
                Math.floorDiv(epochSeconds, intervalSeconds)
                        * intervalSeconds;

        OffsetDateTime slotStart =
                Instant.ofEpochSecond(slotStartSeconds)
                        .atOffset(ZoneOffset.UTC);

        return forecastRepository
                .existsByInstrumentAndTimeframeAndGeneratedAtBetween(
                        instrument,
                        timeframe,
                        slotStart,
                        generatedAt
                );
    }

    private long getGenerationIntervalSeconds(String timeframe) {

        return switch (timeframe) {
            case "15M" -> FIFTEEN_MINUTES;
            case "1H" -> ONE_HOUR;
            case "4H" -> FOUR_HOURS;

            default -> throw new IllegalArgumentException(
                    "Unsupported intraday timeframe: " + timeframe);
        };
    }

    private OffsetDateTime calculateTargetTime(
            OffsetDateTime generatedAt,
            String timeframe) {

        return switch (timeframe) {

            case "15M" ->
                    nextTradableBoundary(generatedAt, FIFTEEN_MINUTES);

            case "1H" ->
                    nextTradableBoundary(generatedAt, ONE_HOUR);

            case "4H" ->
                    nextTradableBoundary(generatedAt, FOUR_HOURS);

            case "1D" ->
                    nextNewYorkDailyClose(generatedAt);

            default -> throw new IllegalArgumentException(
                    "Unsupported timeframe: " + timeframe);
        };
    }

    private OffsetDateTime nextTradableBoundary(
            OffsetDateTime generatedAt,
            long intervalSeconds) {

        long epochSeconds = generatedAt.toEpochSecond();

        long nextBoundary =
                (Math.floorDiv(epochSeconds, intervalSeconds) + 1)
                        * intervalSeconds;

        OffsetDateTime candidate =
                Instant.ofEpochSecond(nextBoundary)
                        .atOffset(ZoneOffset.UTC);

        for (int i = 0; i < MAX_BOUNDARY_SEARCH_STEPS; i++) {

            OffsetDateTime candleStart =
                    candidate.minusSeconds(intervalSeconds);

            if (isTradingIntervalOpen(candleStart, candidate)) {
                return candidate;
            }

            candidate = candidate.plusSeconds(intervalSeconds);
        }

        throw new IllegalStateException(
                "Could not find a valid trading boundary for timeframe.");
    }

    private boolean isTradingIntervalOpen(
            OffsetDateTime start,
            OffsetDateTime end) {

        OffsetDateTime cursor = start;

        while (cursor.isBefore(end)) {

            if (!isMarketOpenAt(cursor)) {
                return false;
            }

            cursor = cursor.plusMinutes(1);
        }

        return true;
    }

    private boolean isMarketOpenAt(OffsetDateTime time) {

        ZonedDateTime newYorkTime =
                time.atZoneSameInstant(NEW_YORK_ZONE);

        DayOfWeek day =
                newYorkTime.getDayOfWeek();

        LocalTime localTime =
                newYorkTime.toLocalTime();

        if (day == DayOfWeek.SATURDAY) {
            return false;
        }

        if (day == DayOfWeek.SUNDAY) {
            return !localTime.isBefore(DAILY_MARKET_REOPEN);
        }

        if (day == DayOfWeek.FRIDAY) {
            return localTime.isBefore(DAILY_SESSION_CLOSE);
        }

        return localTime.isBefore(DAILY_SESSION_CLOSE)
                || !localTime.isBefore(DAILY_MARKET_REOPEN);
    }

    private OffsetDateTime nextNewYorkDailyClose(
            OffsetDateTime generatedAt) {

        ZonedDateTime newYorkNow =
                generatedAt.atZoneSameInstant(NEW_YORK_ZONE);

        ZonedDateTime nextClose =
                newYorkNow.toLocalDate()
                        .atTime(DAILY_SESSION_CLOSE)
                        .atZone(NEW_YORK_ZONE);

        if (!nextClose.toInstant().isAfter(generatedAt.toInstant())) {
            nextClose = nextClose.plusDays(1);
        }

        while (nextClose.getDayOfWeek() == DayOfWeek.SATURDAY
                || nextClose.getDayOfWeek() == DayOfWeek.SUNDAY) {

            nextClose = nextClose.plusDays(1);
        }

        return nextClose.toInstant().atOffset(ZoneOffset.UTC);
    }
}
