
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.exception.ResourceNotFoundException;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class TechnicalAnalysisService {

    private static final int PERIOD = 14;
    private static final int MAX_CANDLES = 500;
    private static final MathContext MATH = MathContext.DECIMAL64;

    private static final ZoneId MARKET_ZONE =
            ZoneId.of("America/New_York");

    private static final LocalTime DAILY_SESSION_START =
            LocalTime.of(17, 0);

    private static final Set<String> SUPPORTED_TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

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
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Timeframe is required.");
        }

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!SUPPORTED_TIMEFRAMES.contains(normalizedTimeframe)) {
            throw new IllegalArgumentException(
                    "Unsupported timeframe. Use 15M, 1H, 4H, or 1D.");
        }

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Instrument not found: " + normalizedSymbol));

        OffsetDateTime completedBefore =
                calculateCompletedBefore(normalizedTimeframe);

        // Retrieve completed candles only.
        List<MarketPrice> allCandles =
                marketPriceRepository.findCompletedCandles(
                        instrument,
                        normalizedTimeframe,
                        completedBefore,
                        PageRequest.of(0, MAX_CANDLES)
                );

        // Exclude Saturday and Sunday from analysis inputs.
        // Raw database records remain untouched.
        List<MarketPrice> candles = allCandles.stream()
                .filter(candle ->
                        isForecastingDay(candle.getCandleTime()))
                .toList();

        if (candles.size() < PERIOD + 1) {
            throw new IllegalArgumentException(
                    "At least 15 completed weekday candles are required. "
                            + "Available after filtering: "
                            + candles.size());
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

    private OffsetDateTime calculateCompletedBefore(String timeframe) {

        ZonedDateTime nowNY =
                OffsetDateTime.now().atZoneSameInstant(MARKET_ZONE);

        if ("1D".equals(timeframe)) {

            // Find the latest New York 5 PM session boundary.
            ZonedDateTime latestSessionBoundary =
                    nowNY.toLocalTime().compareTo(DAILY_SESSION_START) >= 0
                            ? nowNY.toLocalDate()
                                    .atTime(DAILY_SESSION_START)
                                    .atZone(MARKET_ZONE)
                            : nowNY.toLocalDate()
                                    .minusDays(1)
                                    .atTime(DAILY_SESSION_START)
                                    .atZone(MARKET_ZONE);

            // Previous session's opening time is the latest
            // completed daily candle's opening time.
            return latestSessionBoundary
                    .minusDays(1)
                    .toOffsetDateTime();
        }

        Duration duration = switch (timeframe) {
            case "15M" -> Duration.ofMinutes(15);
            case "1H" -> Duration.ofHours(1);
            case "4H" -> Duration.ofHours(4);
            default -> throw new IllegalArgumentException(
                    "Unsupported timeframe: " + timeframe);
        };

        return OffsetDateTime.now().minus(duration);
    }

    private boolean isForecastingDay(OffsetDateTime candleTime) {

        if (candleTime == null) {
            return false;
        }

        DayOfWeek day = candleTime
                .atZoneSameInstant(MARKET_ZONE)
                .getDayOfWeek();

        return day != DayOfWeek.SATURDAY
                && day != DayOfWeek.SUNDAY;
    }

    private BigDecimal calculateSma(List<MarketPrice> candles) {

        BigDecimal sum = BigDecimal.ZERO;

        for (int i = 0; i < PERIOD; i++) {
            sum = sum.add(candles.get(i).getClose());
        }

        return sum.divide(
                BigDecimal.valueOf(PERIOD),
                8,
                RoundingMode.HALF_UP);
    }

    private BigDecimal calculateEma(List<MarketPrice> candles) {

        BigDecimal multiplier = BigDecimal.valueOf(2)
                .divide(BigDecimal.valueOf(PERIOD + 1), MATH);

        // Initialize EMA with the oldest 14 closes.
        BigDecimal sum = BigDecimal.ZERO;

        for (int i = candles.size() - PERIOD;
             i < candles.size(); i++) {

            sum = sum.add(candles.get(i).getClose());
        }

        BigDecimal ema = sum.divide(
                BigDecimal.valueOf(PERIOD), MATH);

        // Process remaining candles from oldest to newest.
        for (int i = candles.size() - PERIOD - 1;
             i >= 0; i--) {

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

        int oldestIndex = candles.size() - 1;

        // Initialize average gain and loss using the oldest
        // 14 price changes.
        for (int i = oldestIndex;
             i > oldestIndex - PERIOD; i--) {

            BigDecimal change = candles.get(i - 1).getClose()
                    .subtract(candles.get(i).getClose());

            if (change.signum() > 0) {
                totalGain = totalGain.add(change);
            } else if (change.signum() < 0) {
                totalLoss = totalLoss.add(change.abs());
            }
        }

        BigDecimal periodValue = BigDecimal.valueOf(PERIOD);

        BigDecimal averageGain =
                totalGain.divide(periodValue, MATH);

        BigDecimal averageLoss =
                totalLoss.divide(periodValue, MATH);

        // Apply Wilder smoothing from oldest to newest.
        for (int i = oldestIndex - PERIOD; i >= 1; i--) {

            BigDecimal change = candles.get(i - 1).getClose()
                    .subtract(candles.get(i).getClose());

            BigDecimal gain = change.signum() > 0
                    ? change : BigDecimal.ZERO;

            BigDecimal loss = change.signum() < 0
                    ? change.abs() : BigDecimal.ZERO;

            averageGain = averageGain
                    .multiply(BigDecimal.valueOf(PERIOD - 1), MATH)
                    .add(gain, MATH)
                    .divide(periodValue, MATH);

            averageLoss = averageLoss
                    .multiply(BigDecimal.valueOf(PERIOD - 1), MATH)
                    .add(loss, MATH)
                    .divide(periodValue, MATH);
        }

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
