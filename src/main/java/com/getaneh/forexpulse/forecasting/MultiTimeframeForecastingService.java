
package com.getaneh.forexpulse.forecasting;

import com.getaneh.forexpulse.analysis.ForexPulseForecastingEngine;
import com.getaneh.forexpulse.analysis.ForexPulseForecastingEngine.ForecastPair;
import com.getaneh.forexpulse.analysis.ForexPulseForecastingEngine.MultiTimeframeForecast;
import com.getaneh.forexpulse.analysis.ForexPulseForecastingEngine.TimeframeForecast;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.exception.ResourceNotFoundException;
import com.getaneh.forexpulse.repository.InstrumentRepository;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Locale;

@Service
public class MultiTimeframeForecastingService {

    private final ForexPulseForecastingEngine forecastingEngine;
    private final InstrumentRepository instrumentRepository;

    public MultiTimeframeForecastingService(
            ForexPulseForecastingEngine forecastingEngine,
            InstrumentRepository instrumentRepository) {

        this.forecastingEngine = forecastingEngine;
        this.instrumentRepository = instrumentRepository;
    }

    public MultiTimeframeResult analyze(String symbol) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required."
            );
        }

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Instrument not found: " + normalizedSymbol
                ));

        // Each timeframe is analyzed independently by the central engine.
        MultiTimeframeForecast analysis =
                forecastingEngine.analyze(instrument.getSymbol());

        if (analysis == null) {
            throw new IllegalStateException(
                    "Multi-timeframe forecasting engine returned no result."
            );
        }

        StrategyResult shortTerm =
                mapStrategy(analysis.shortTerm());

        StrategyResult longTerm =
                mapStrategy(analysis.longTerm());

        String reason = determineReason(
                shortTerm,
                longTerm
        );

        return new MultiTimeframeResult(
                instrument.getSymbol(),
                shortTerm,
                longTerm,
                reason
        );
    }

    /**
     * Maps the central engine's paired strategy result.
     *
     * An unavailable timeframe remains UNAVAILABLE.
     * It must never be converted into a genuine NEUTRAL result.
     *
     * This service does not override BUY, SELL or WAIT.
     */
    private StrategyResult mapStrategy(ForecastPair pair) {

        if (pair == null) {
            throw new IllegalStateException(
                    "Multi-timeframe analysis returned a missing strategy pair."
            );
        }

        TimeframeForecast first = pair.firstTimeframe();
        TimeframeForecast second = pair.secondTimeframe();

        if (first == null || second == null) {
            throw new IllegalStateException(
                    "Multi-timeframe analysis returned incomplete timeframe results."
            );
        }

        boolean firstAvailable = first.available();
        boolean secondAvailable = second.available();

        BigDecimal probability = pair.probability();

        BigDecimal confidenceScore =
                pair.confidencePercentage();

        String signal = normalizeSignal(pair.signal());

        return new StrategyResult(
                pair.strategy(),
                first.timeframe(),
                normalizeDirection(first.predictedDirection()),
                second.timeframe(),
                normalizeDirection(second.predictedDirection()),
                pair.directionAgreement(),
                normalizeDirection(pair.predictedDirection()),
                confidenceScore,
                probability,
                signal,
                firstAvailable,
                secondAvailable,
                pair.reason()
        );
    }

    /**
     * Provides an overall explanation of both paired strategies.
     */
    private String determineReason(
            StrategyResult shortTerm,
            StrategyResult longTerm) {

        boolean shortConfirmed =
                isConfirmedSignal(shortTerm.signal());

        boolean longConfirmed =
                isConfirmedSignal(longTerm.signal());

        if (shortConfirmed && longConfirmed) {
            return "BOTH_STRATEGIES_CONFIRMED";
        }

        if (shortConfirmed) {
            return "SHORT_TERM_CONFIRMED_LONG_TERM_WAIT";
        }

        if (longConfirmed) {
            return "LONG_TERM_CONFIRMED_SHORT_TERM_WAIT";
        }

        boolean anyUnavailable =
                !shortTerm.firstTimeframeAvailable()
                        || !shortTerm.secondTimeframeAvailable()
                        || !longTerm.firstTimeframeAvailable()
                        || !longTerm.secondTimeframeAvailable();

        if (anyUnavailable) {
            return "ONE_OR_MORE_TIMEFRAMES_UNAVAILABLE";
        }

        if (shortTerm.agreement() || longTerm.agreement()) {
            return "TIMEFRAME_DIRECTIONS_AGREE_BUT_CONFIDENCE_BELOW_70";
        }

        return "TIMEFRAME_DIRECTIONS_DO_NOT_AGREE_OR_ARE_NEUTRAL";
    }

    private boolean isConfirmedSignal(String signal) {
        return "BUY".equals(signal) || "SELL".equals(signal);
    }

    private String normalizeSignal(String signal) {

        if (signal == null) {
            return "WAIT";
        }

        return switch (signal.trim().toUpperCase(Locale.ROOT)) {
            case "BUY" -> "BUY";
            case "SELL" -> "SELL";
            default -> "WAIT";
        };
    }

    /**
     * Preserves MIXED as a distinct direction.
     *
     * BULLISH and UP are normalized to UP.
     * BEARISH and DOWN are normalized to DOWN.
     * MIXED, NEUTRAL and UNAVAILABLE remain distinct.
     */
    private String normalizeDirection(String direction) {

        if (direction == null) {
            return "NEUTRAL";
        }

        return switch (direction.trim().toUpperCase(Locale.ROOT)) {
            case "BULLISH", "UP" -> "UP";
            case "BEARISH", "DOWN" -> "DOWN";
            case "MIXED" -> "MIXED";
            case "NEUTRAL" -> "NEUTRAL";
            case "UNAVAILABLE" -> "UNAVAILABLE";
            default -> "NEUTRAL";
        };
    }

    public record StrategyResult(
            String strategy,
            String firstTimeframe,
            String firstDirection,
            String secondTimeframe,
            String secondDirection,
            boolean agreement,
            String direction,
            BigDecimal confidenceScore,
            BigDecimal probability,
            String signal,
            boolean firstTimeframeAvailable,
            boolean secondTimeframeAvailable,
            String reason
    ) {}

    public record MultiTimeframeResult(
            String symbol,
            StrategyResult shortTerm,
            StrategyResult longTerm,
            String reason
    ) {}
}
