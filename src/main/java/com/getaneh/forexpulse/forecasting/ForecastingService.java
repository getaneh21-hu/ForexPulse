


package com.getaneh.forexpulse.forecasting;

import com.getaneh.forexpulse.analysis.TechnicalAnalysisService;
import com.getaneh.forexpulse.entity.Forecast;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.repository.ForecastRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Set;

@Service
public class ForecastingService {

    private static final Set<String> TIMEFRAMES =
            Set.of("15M", "4H", "1D", "1W");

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
    public Forecast generateForecast(String symbol, String timeframe) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Symbol is required.");
        }

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException("Timeframe is required.");
        }

        String normalizedSymbol = symbol.trim().toUpperCase(Locale.ROOT);
        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!TIMEFRAMES.contains(normalizedTimeframe)) {
            throw new IllegalArgumentException(
                    "Timeframe must be 15M, 4H, 1D, or 1W.");
        }

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Instrument not found: " + normalizedSymbol));

        TechnicalAnalysisService.AnalysisResult analysis =
                analysisService.analyze(normalizedSymbol, normalizedTimeframe);

        BigDecimal rsi = analysis.rsi14();
        String direction = determineDirection(analysis.trend(), rsi);

        BigDecimal predictedPrice = calculatePredictedPrice(
                analysis.latestClose(),
                analysis.sma14(),
                analysis.ema14(),
                direction
        );

        BigDecimal confidence = calculateConfidence(
                analysis.trend(), rsi, direction
        );

        OffsetDateTime generatedAt = OffsetDateTime.now();

        Forecast forecast = new Forecast();
        forecast.setInstrument(instrument);
        forecast.setTimeframe(normalizedTimeframe);
        forecast.setPredictedPrice(predictedPrice);
        forecast.setPredictedDirection(direction);
        forecast.setConfidenceScore(confidence);
        forecast.setModelName("ForexPulse Technical Analysis");
        forecast.setModelVersion("1.0");
        forecast.setGeneratedAt(generatedAt);
        forecast.setTargetTime(generatedAt.plus(
                timeframeDuration(normalizedTimeframe)));

        return forecastRepository.save(forecast);
    }

    private String determineDirection(String trend, BigDecimal rsi) {

        if ("BULLISH".equals(trend)
                && rsi.compareTo(BigDecimal.valueOf(70)) < 0) {
            return "BUY";
        }

        if ("BEARISH".equals(trend)
                && rsi.compareTo(BigDecimal.valueOf(30)) > 0) {
            return "SELL";
        }

        return "WAIT";
    }

    private BigDecimal calculatePredictedPrice(
            BigDecimal current,
            BigDecimal sma,
            BigDecimal ema,
            String direction) {

        if ("WAIT".equals(direction)) {
            return current.setScale(8, RoundingMode.HALF_UP);
        }

        BigDecimal average = sma.add(ema)
                .divide(BigDecimal.valueOf(2), 8, RoundingMode.HALF_UP);

        // Small, transparent projection toward the indicator average.
        BigDecimal adjustment = average.subtract(current)
                .multiply(new BigDecimal("0.10"));

        return current.add(adjustment)
                .max(new BigDecimal("0.00000001"))
                .setScale(8, RoundingMode.HALF_UP);
    }

    private BigDecimal calculateConfidence(
            String trend,
            BigDecimal rsi,
            String direction) {

        if ("WAIT".equals(direction)) {
            return new BigDecimal("50.0000");
        }

        BigDecimal confidence = new BigDecimal("60");

        if (("BULLISH".equals(trend)
                && rsi.compareTo(BigDecimal.valueOf(50)) > 0)
                || ("BEARISH".equals(trend)
                && rsi.compareTo(BigDecimal.valueOf(50)) < 0)) {
            confidence = confidence.add(new BigDecimal("10"));
        }

        return confidence.min(new BigDecimal("85"))
                .setScale(4, RoundingMode.HALF_UP);
    }

    private java.time.Duration timeframeDuration(String timeframe) {

        return switch (timeframe) {
            case "15M" -> java.time.Duration.ofMinutes(15);
            case "4H" -> java.time.Duration.ofHours(4);
            case "1D" -> java.time.Duration.ofDays(1);
            case "1W" -> java.time.Duration.ofDays(7);
            default -> throw new IllegalArgumentException(
                    "Unsupported timeframe.");
        };
    }
}

