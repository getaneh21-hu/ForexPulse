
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
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Set;

@Service
public class ForecastingService {

    private static final Set<String> TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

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
            String symbol, String timeframe) {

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

        TechnicalAnalysisService.AnalysisResult analysis =
                analysisService.analyze(
                        normalizedSymbol, normalizedTimeframe);

        BigDecimal rsi = analysis.rsi14();

        String direction = determineDirection(
                analysis.trend(), rsi);

        BigDecimal predictedPrice = calculatePredictedPrice(
                analysis.latestClose(),
                analysis.sma14(),
                analysis.ema14(),
                direction
        );

        OffsetDateTime generatedAt = OffsetDateTime.now();

        Forecast forecast = new Forecast();
        forecast.setInstrument(instrument);
        forecast.setTimeframe(normalizedTimeframe);
        forecast.setPredictedPrice(predictedPrice);
        forecast.setPredictedDirection(direction);

        // No calibrated probability is available yet.
        forecast.setConfidenceScore(null);

        // Keep the signal WAIT until probability is validated.
        forecast.setSignal("WAIT");

        forecast.setModelName("ForexPulse Technical Analysis");
        forecast.setModelVersion("1.1");
        forecast.setGeneratedAt(generatedAt);
        forecast.setTargetTime(
                generatedAt.plus(
                        timeframeDuration(normalizedTimeframe)));

        Forecast savedForecast = forecastRepository.save(forecast);

        return ForecastResponse.from(savedForecast);
    }

    private String determineDirection(
            String trend, BigDecimal rsi) {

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

    private Duration timeframeDuration(String timeframe) {

        return switch (timeframe) {
            case "15M" -> Duration.ofMinutes(15);
            case "1H" -> Duration.ofHours(1);
            case "4H" -> Duration.ofHours(4);
            case "1D" -> Duration.ofDays(1);
            default -> throw new IllegalArgumentException(
                    "Unsupported timeframe.");
        };
    }
}
