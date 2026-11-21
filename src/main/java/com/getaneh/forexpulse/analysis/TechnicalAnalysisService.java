
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.exception.ResourceNotFoundException;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class TechnicalAnalysisService {

    private static final int PERIOD = 14;
    private static final MathContext MATH = MathContext.DECIMAL64;

    private static final Set<String> SUPPORTED_TIMEFRAMES =
            Set.of("15M", "4H", "1D", "1W");

    private final InstrumentRepository instrumentRepository;
    private final MarketPriceRepository marketPriceRepository;

    public TechnicalAnalysisService(
            InstrumentRepository instrumentRepository,
            MarketPriceRepository marketPriceRepository) {
        this.instrumentRepository = instrumentRepository;
        this.marketPriceRepository = marketPriceRepository;
    }

    public AnalysisResult analyze(String symbol, String timeframe) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Instrument symbol is required.");
        }

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException("Timeframe is required.");
        }

        String normalizedSymbol = symbol.trim().toUpperCase(Locale.ROOT);
        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!SUPPORTED_TIMEFRAMES.contains(normalizedTimeframe)) {
            throw new IllegalArgumentException(
                    "Unsupported timeframe. Use 15M, 4H, 1D, or 1W.");
        }

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Instrument not found: " + normalizedSymbol));

        List<MarketPrice> candles = marketPriceRepository
                .findByInstrumentAndTimeframeOrderByCandleTimeDesc(
                        instrument, normalizedTimeframe);

        if (candles.size() < PERIOD + 1) {
            throw new IllegalArgumentException(
                    "At least 15 historical candles are required for analysis.");
        }

        BigDecimal latestClose = candles.get(0).getClose();

        BigDecimal sma = calculateSma(candles);
        BigDecimal ema = calculateEma(candles);
        BigDecimal rsi = calculateRsi(candles);

        String trend;

        if (latestClose.compareTo(sma) > 0
                && latestClose.compareTo(ema) > 0) {
            trend = "BULLISH";
        } else if (latestClose.compareTo(sma) < 0
                && latestClose.compareTo(ema) < 0) {
            trend = "BEARISH";
        } else {
            trend = "NEUTRAL";
        }

        return new AnalysisResult(
                instrument.getSymbol(),
                normalizedTimeframe,
                latestClose,
                sma,
                ema,
                rsi,
                trend,
                candles.get(0).getCandleTime(),
                OffsetDateTime.now()
        );
    }

    private BigDecimal calculateSma(List<MarketPrice> candles) {

        BigDecimal sum = BigDecimal.ZERO;

        for (int i = 0; i < PERIOD; i++) {
            sum = sum.add(candles.get(i).getClose());
        }

        return sum.divide(
                BigDecimal.valueOf(PERIOD), 8, RoundingMode.HALF_UP);
    }

    private BigDecimal calculateEma(List<MarketPrice> candles) {

        BigDecimal multiplier = BigDecimal.valueOf(2)
                .divide(BigDecimal.valueOf(PERIOD + 1), MATH);

        BigDecimal ema = candles.get(candles.size() - 1).getClose();

        // Process candles from oldest to newest.
        for (int i = candles.size() - 2; i >= 0; i--) {

            BigDecimal close = candles.get(i).getClose();

            ema = close.subtract(ema)
                    .multiply(multiplier, MATH)
                    .add(ema, MATH);
        }

        return ema.setScale(8, RoundingMode.HALF_UP);
    }

    private BigDecimal calculateRsi(List<MarketPrice> candles) {

        BigDecimal totalGain = BigDecimal.ZERO;
        BigDecimal totalLoss = BigDecimal.ZERO;

        for (int i = 0; i < PERIOD; i++) {

            BigDecimal change = candles.get(i).getClose()
                    .subtract(candles.get(i + 1).getClose());

            if (change.signum() > 0) {
                totalGain = totalGain.add(change);
            } else if (change.signum() < 0) {
                totalLoss = totalLoss.add(change.abs());
            }
        }

        BigDecimal averageGain = totalGain.divide(
                BigDecimal.valueOf(PERIOD), MATH);

        BigDecimal averageLoss = totalLoss.divide(
                BigDecimal.valueOf(PERIOD), MATH);

        if (averageLoss.signum() == 0) {
            return averageGain.signum() == 0
                    ? BigDecimal.valueOf(50)
                    : BigDecimal.valueOf(100);
        }

        BigDecimal relativeStrength =
                averageGain.divide(averageLoss, MATH);

        BigDecimal rsi = BigDecimal.valueOf(100).subtract(
                BigDecimal.valueOf(100).divide(
                        BigDecimal.ONE.add(relativeStrength), MATH));

        return rsi.setScale(4, RoundingMode.HALF_UP);
    }

    public record AnalysisResult(
            String symbol,
            String timeframe,
            BigDecimal latestClose,
            BigDecimal sma14,
            BigDecimal ema14,
            BigDecimal rsi14,
            String trend,
            OffsetDateTime latestCandleTime,
            OffsetDateTime analyzedAt
    ) {}
}