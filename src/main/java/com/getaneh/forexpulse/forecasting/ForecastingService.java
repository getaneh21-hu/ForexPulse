
package com.getaneh.forexpulse.forecasting;

import com.getaneh.forexpulse.analysis.ForexPulseForecastingEngine;
import com.getaneh.forexpulse.analysis.MarketTrendService;
import com.getaneh.forexpulse.dto.ForecastResponse;
import com.getaneh.forexpulse.entity.Forecast;
import com.getaneh.forexpulse.entity.ForecastContributingStrategy;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.marketdata.MarketSessionService;
import com.getaneh.forexpulse.repository.ForecastRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.OffsetDateTime;
import java.time.LocalTime;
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

    private static final long FIFTEEN_MINUTES = 15 * 60L;
    private static final long ONE_HOUR = 60 * 60L;
    private static final long FOUR_HOURS = 4 * 60 * 60L;

    private static final int MAX_BOUNDARY_SEARCH_STEPS = 7 * 24 * 4;

    private final ForexPulseForecastingEngine forecastingEngine;
    private final MarketTrendService marketTrendService;
    private final InstrumentRepository instrumentRepository;
    private final ForecastRepository forecastRepository;
    private final MarketSessionService marketSessionService;

    public ForecastingService(
            ForexPulseForecastingEngine forecastingEngine,
            MarketTrendService marketTrendService,
            InstrumentRepository instrumentRepository,
            ForecastRepository forecastRepository,
            MarketSessionService marketSessionService) {

        this.forecastingEngine = forecastingEngine;
        this.marketTrendService = marketTrendService;
        this.instrumentRepository = instrumentRepository;
        this.forecastRepository = forecastRepository;
        this.marketSessionService = marketSessionService;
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

        /*
         * Retrieve the latest valid completed candle without
         * running the forecasting engine or strategy detectors.
         */
        OffsetDateTime sourceCandleTime =
                marketTrendService.getLatestValidCompletedCandleTime(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        /*
         * Return the persisted forecast if this exact candle
         * has already been forecast.
         */
        Forecast existingForecast =
                forecastRepository
                        .findFirstByInstrumentAndTimeframeAndSourceCandleTime(
                                instrument,
                                normalizedTimeframe,
                                sourceCandleTime
                        )
                        .orElse(null);

        if (existingForecast != null) {
            return ForecastResponse.from(existingForecast);
        }

        OffsetDateTime targetTime =
                calculateTargetTime(
                        generatedAt,
                        normalizedTimeframe
                );

        /*
         * Run full price-action analysis only for a new candle.
         */
        ForexPulseForecastingEngine.TimeframeForecast analysis =
                forecastingEngine.analyzeTimeframe(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        if (analysis == null
                || analysis.marketTrend() == null
                || analysis.marketTrend().latestClose() == null
                || analysis.marketTrend().latestCandleTime() == null) {

            throw new IllegalStateException(
                    "Price-action analysis did not return a valid "
                            + "market price and source candle timestamp.");
        }

        /*
         * Prevent saving a forecast if market data changed
         * between the initial timestamp lookup and analysis.
         */
        OffsetDateTime analyzedCandleTime =
                analysis.marketTrend().latestCandleTime();

        if (!sourceCandleTime.toInstant().equals(
                analyzedCandleTime.toInstant())) {

            throw new IllegalStateException(
                    "Market data changed during forecast generation. "
                    + "Expected candle: " + sourceCandleTime
                    + ", analyzed candle: " + analyzedCandleTime
                    + ". Retry forecast generation.");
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

            throw new IllegalStateException(
                    "Forecast confidence is missing or invalid for "
                            + normalizedSymbol + " " + normalizedTimeframe
            );
        }

        // Individual timeframe forecasts must always remain WAIT.
        String signal = determineIndividualSignal(
                direction,
                confidenceScore
        );

        // No validated price-target model exists yet.
        BigDecimal predictedPrice = null;

        Forecast forecast = new Forecast();

        forecast.setInstrument(instrument);
        forecast.setTimeframe(normalizedTimeframe);

        forecast.setSourceCandleTime(sourceCandleTime);

        forecast.setReferencePrice(currentPrice);
        forecast.setPredictedPrice(predictedPrice);
        forecast.setPredictedDirection(direction);

        // Persist heuristic confidence, not win probability.
        forecast.setConfidenceScore(confidenceScore);

        // Individual timeframe signal is always WAIT.
        forecast.setSignal(signal);

        forecast.setModelName("ForexPulse Price Action");
        forecast.setModelVersion("2.1");

        forecast.setGeneratedAt(generatedAt);
        forecast.setTargetTime(targetTime);

        if (analysis.contributingStrategies() != null) {
            for (ForexPulseForecastingEngine.ContributingStrategy strategy
                    : analysis.contributingStrategies()) {

                validateContributingStrategy(strategy);

                forecast.addContributingStrategy(
                        new ForecastContributingStrategy(
                                strategy.strategyId(),
                                strategy.strategyName(),
                                strategy.direction(),
                                strategy.confidenceScore(),
                                strategy.confirmationTime()
                        )
                );
            }
        }

        try {
            Forecast savedForecast =
                    forecastRepository.saveAndFlush(forecast);

            return ForecastResponse.from(savedForecast);

        } catch (DataIntegrityViolationException exception) {

            /*
             * The database unique index is the final protection
             * against simultaneous duplicate forecast inserts.
             */
            Forecast concurrentForecast =
                    forecastRepository
                            .findFirstByInstrumentAndTimeframeAndSourceCandleTime(
                                    instrument,
                                    normalizedTimeframe,
                                    sourceCandleTime
                            )
                            .orElse(null);

            if (concurrentForecast != null) {
                return ForecastResponse.from(concurrentForecast);
            }

            throw exception;
        }
    }

    private void validateContributingStrategy(
            ForexPulseForecastingEngine.ContributingStrategy strategy) {

        if (strategy == null
                || strategy.strategyId() == null
                || strategy.strategyId().isBlank()
                || strategy.strategyName() == null
                || strategy.strategyName().isBlank()
                || strategy.confirmationTime() == null
                || strategy.confidenceScore() == null
                || strategy.confidenceScore().compareTo(
                        BigDecimal.ZERO) <= 0
                || strategy.confidenceScore().compareTo(
                        new BigDecimal("100")) > 0
                || (!"BULLISH".equals(strategy.direction())
                && !"BEARISH".equals(strategy.direction()))) {

            throw new IllegalStateException(
                    "A contributing strategy contains missing or invalid evidence metadata.");
        }
    }

    private String determineIndividualSignal(
            String direction,
            BigDecimal confidenceScore) {

        return "WAIT";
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
                java.time.Instant.ofEpochSecond(nextBoundary)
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
        return marketSessionService.isMarketOpenAt(time.toInstant());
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
