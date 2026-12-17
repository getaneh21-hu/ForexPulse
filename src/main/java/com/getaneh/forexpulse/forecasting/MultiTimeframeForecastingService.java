
package com.getaneh.forexpulse.forecasting;

import com.getaneh.forexpulse.analysis.MarketTrendService;
import com.getaneh.forexpulse.analysis.MarketTrendService.TrendResult;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.exception.ResourceNotFoundException;
import com.getaneh.forexpulse.repository.InstrumentRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class MultiTimeframeForecastingService {

    private static final BigDecimal REQUIRED_PROBABILITY =
            new BigDecimal("75.00");

    private final MarketTrendService marketTrendService;
    private final InstrumentRepository instrumentRepository;

    public MultiTimeframeForecastingService(
            MarketTrendService marketTrendService,
            InstrumentRepository instrumentRepository) {

        this.marketTrendService = marketTrendService;
        this.instrumentRepository = instrumentRepository;
    }

    public MultiTimeframeResult analyze(String symbol) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Instrument not found: " + normalizedSymbol));

        String validatedSymbol = instrument.getSymbol();

        StrategyResult shortTerm = evaluatePair(
                "SHORT_TERM",
                "15M",
                "4H",
                validatedSymbol
        );

        StrategyResult longTerm = evaluatePair(
                "LONG_TERM",
                "1H",
                "1D",
                validatedSymbol
        );

        String reason;

        if (shortTerm.agreement() || longTerm.agreement()) {
            reason = "TIMEFRAME_DIRECTIONS_AGREE_BUT_PROBABILITY_IS_NOT_VALIDATED";
        } else {
            reason = "TIMEFRAME_DIRECTIONS_DO_NOT_AGREE_OR_ARE_NEUTRAL";
        }

        return new MultiTimeframeResult(
                validatedSymbol,
                shortTerm,
                longTerm,
                reason
        );
    }

    private StrategyResult evaluatePair(
            String strategy,
            String firstTimeframe,
            String secondTimeframe,
            String symbol) {

        TrendResult firstTrend =
                marketTrendService.analyze(symbol, firstTimeframe);

        TrendResult secondTrend =
                marketTrendService.analyze(symbol, secondTimeframe);

        String firstDirection =
                normalizeDirection(firstTrend.direction());

        String secondDirection =
                normalizeDirection(secondTrend.direction());

        boolean agreement =
                !firstDirection.equals("NEUTRAL")
                        && firstDirection.equals(secondDirection);

        String direction = agreement
                ? firstDirection
                : "NEUTRAL";

        // Probability is not validated yet.
        BigDecimal probability = null;

        String signal = determineSignal(
                agreement,
                probability
        );

        return new StrategyResult(
                strategy,
                firstTimeframe,
                firstDirection,
                secondTimeframe,
                secondDirection,
                agreement,
                direction,
                probability,
                signal
        );
    }

    private String normalizeDirection(String direction) {

        if (direction == null) {
            return "NEUTRAL";
        }

        return switch (direction.trim().toUpperCase(Locale.ROOT)) {
            case "BULLISH", "UP" -> "UP";
            case "BEARISH", "DOWN" -> "DOWN";
            default -> "NEUTRAL";
        };
    }

    private String determineSignal(
            boolean agreement,
            BigDecimal probability) {

        if (!agreement || probability == null) {
            return "WAIT";
        }

        if (probability.compareTo(REQUIRED_PROBABILITY) < 0) {
            return "WAIT";
        }

        return "WAIT";
    }

    public record StrategyResult(
            String strategy,
            String firstTimeframe,
            String firstDirection,
            String secondTimeframe,
            String secondDirection,
            boolean agreement,
            String direction,
            BigDecimal probability,
            String signal
    ) {}

    public record MultiTimeframeResult(
            String symbol,
            StrategyResult shortTerm,
            StrategyResult longTerm,
            String reason
    ) {}
}
