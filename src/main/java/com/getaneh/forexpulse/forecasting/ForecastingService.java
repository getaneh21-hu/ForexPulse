
package com.getaneh.forexpulse.forecasting;

import com.getaneh.forexpulse.analysis.TechnicalAnalysisService;
import com.getaneh.forexpulse.dto.ForecastResponse;
import com.getaneh.forexpulse.entity.Forecast;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.repository.ForecastRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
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

    private static final Set<String> TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

    private static final ZoneId NEW_YORK_ZONE =
            ZoneId.of("America/New_York");

    private static final LocalTime DAILY_SESSION_CLOSE =
            LocalTime.of(17, 0);

    private final TechnicalAnalysisService analysisService;
    private final InstrumentRepository instrumentRepository;
    private final ForecastRepository forecastRepository;

    public ForecastingService(
            TechnicalAnalysisService analysisService,
            InstrumentRepository instrumentRepository,
            ForecastRepository forecastRepository) {

        this.analysisService = analysisService;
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

        if (!TIMEFRAMES.contains(normalizedTimeframe)) {
            throw new IllegalArgumentException(
                    "Timeframe must be 15M, 1H, 4H, or 1D.");
        }

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Instrument not found: " + normalizedSymbol));

        OffsetDateTime generatedAt =
                OffsetDateTime.now(ZoneOffset.UTC);

        // Prevent duplicate forecasts within the current time slot.
        long intervalSeconds =
                getGenerationIntervalSeconds(normalizedTimeframe);

        long epochSeconds = generatedAt.toEpochSecond();

        long slotStartSeconds =
                Math.floorDiv(epochSeconds, intervalSeconds)
                        * intervalSeconds;

        OffsetDateTime slotStart =
                Instant.ofEpochSecond(slotStartSeconds)
                        .atOffset(ZoneOffset.UTC);

        boolean alreadyGenerated =
                forecastRepository
                        .existsByInstrumentAndTimeframeAndGeneratedAtBetween(
                                instrument,
                                normalizedTimeframe,
                                slotStart,
                                generatedAt
                        );

        // Return the existing forecast only when this slot already has one.
        if (alreadyGenerated) {

            Forecast existingForecast =
                    forecastRepository
                            .findFirstByInstrumentAndTimeframeOrderByGeneratedAtDesc(
                                    instrument,
                                    normalizedTimeframe
                            )
                            .orElseThrow();

            return ForecastResponse.from(existingForecast);
        }

        // Run technical analysis.
        TechnicalAnalysisService.AnalysisResult analysis =
                analysisService.analyze(
                        normalizedSymbol,
                        normalizedTimeframe);

        BigDecimal currentPrice = analysis.latestClose();
        BigDecimal rsi = analysis.rsi14();

        // Forecast direction: UP, DOWN, or NEUTRAL.
        String direction = determineDirection(
                analysis.trend(),
                rsi);

        BigDecimal predictedPrice = calculatePredictedPrice(
                currentPrice,
                analysis.sma14(),
                analysis.ema14(),
                direction);

        OffsetDateTime targetTime =
                calculateTargetTime(
                        generatedAt,
                        normalizedTimeframe);

        // Create forecast record.
        Forecast forecast = new Forecast();

        forecast.setInstrument(instrument);
        forecast.setTimeframe(normalizedTimeframe);

        forecast.setReferencePrice(currentPrice);
        forecast.setPredictedPrice(predictedPrice);
        forecast.setPredictedDirection(direction);

        // Probability remains unavailable until validated.
        forecast.setConfidenceScore(null);

        // No BUY/SELL without validated probability.
        forecast.setSignal("WAIT");

        forecast.setModelName(
                "ForexPulse Technical Analysis");

        forecast.setModelVersion("1.1");

        forecast.setGeneratedAt(generatedAt);
        forecast.setTargetTime(targetTime);

        Forecast savedForecast =
                forecastRepository.save(forecast);

        return ForecastResponse.from(savedForecast);
    }

    private long getGenerationIntervalSeconds(String timeframe) {

        return switch (timeframe) {
            case "15M" -> 15 * 60;
            case "1H", "4H", "1D" -> 60 * 60;

            default -> throw new IllegalArgumentException(
                    "Unsupported timeframe: " + timeframe);
        };
    }

    private String determineDirection(
            String trend,
            BigDecimal rsi) {

        if ("BULLISH".equals(trend)
                && rsi.compareTo(BigDecimal.valueOf(70)) < 0) {
            return "UP";
        }

        if ("BEARISH".equals(trend)
                && rsi.compareTo(BigDecimal.valueOf(30)) > 0) {
            return "DOWN";
        }

        return "NEUTRAL";
    }

    private BigDecimal calculatePredictedPrice(
            BigDecimal current,
            BigDecimal sma,
            BigDecimal ema,
            String direction) {

        if ("NEUTRAL".equals(direction)) {
            return current.setScale(8, RoundingMode.HALF_UP);
        }

        BigDecimal average = sma.add(ema)
                .divide(
                        BigDecimal.valueOf(2),
                        8,
                        RoundingMode.HALF_UP);

        BigDecimal adjustment = average.subtract(current)
                .abs()
                .multiply(new BigDecimal("0.10"));

        BigDecimal predicted;

        if ("UP".equals(direction)) {
            predicted = current.add(adjustment);
        } else {
            predicted = current.subtract(adjustment);
        }

        return predicted
                .max(new BigDecimal("0.00000001"))
                .setScale(8, RoundingMode.HALF_UP);
    }

    private OffsetDateTime calculateTargetTime(
            OffsetDateTime generatedAt,
            String timeframe) {

        return switch (timeframe) {
            case "15M" -> nextUtcBoundary(generatedAt, 15 * 60);
            case "1H" -> nextUtcBoundary(generatedAt, 60 * 60);
            case "4H" -> nextUtcBoundary(generatedAt, 4 * 60 * 60);
            case "1D" -> nextNewYorkDailyClose(generatedAt);

            default -> throw new IllegalArgumentException(
                    "Unsupported timeframe: " + timeframe);
        };
    }

    private OffsetDateTime nextUtcBoundary(
            OffsetDateTime generatedAt,
            long intervalSeconds) {

        long epochSeconds = generatedAt.toEpochSecond();

        long nextBoundary =
                (Math.floorDiv(epochSeconds, intervalSeconds) + 1)
                        * intervalSeconds;

        return Instant.ofEpochSecond(nextBoundary)
                .atOffset(ZoneOffset.UTC);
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
