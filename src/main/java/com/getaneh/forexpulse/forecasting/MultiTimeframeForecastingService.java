
package com.getaneh.forexpulse.forecasting;

import com.getaneh.forexpulse.analysis.ForexPulseForecastingEngine;
import com.getaneh.forexpulse.analysis.ForexPulseForecastingEngine.ForecastPair;
import com.getaneh.forexpulse.analysis.ForexPulseForecastingEngine.MultiTimeframeForecast;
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

        // Use the central engine as the single analysis source.
        MultiTimeframeForecast analysis =
                forecastingEngine.analyze(instrument.getSymbol());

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
     * The engine is responsible for deciding BUY, SELL or WAIT.
     * This service must never override that decision.
     *
     * Heuristic confidence is exposed separately from probability.
     */
    private StrategyResult mapStrategy(ForecastPair pair) {

        if (pair == null
                || pair.firstTimeframe() == null
                || pair.secondTimeframe() == null) {

            throw new IllegalStateException(
                    "Multi-timeframe analysis returned incomplete results."
            );
        }

        BigDecimal probability = pair.probability();

        BigDecimal confidenceScore =
                pair.confidencePercentage();

        // Preserve the decision made by the central engine.
        String signal = normalizeSignal(pair.signal());

        return new StrategyResult(
                pair.strategy(),
                pair.firstTimeframe().timeframe(),
                normalizeDirection(
                        pair.firstTimeframe().predictedDirection()
                ),
                pair.secondTimeframe().timeframe(),
                normalizeDirection(
                        pair.secondTimeframe().predictedDirection()
                ),
                pair.directionAgreement(),
                normalizeDirection(pair.predictedDirection()),
                confidenceScore,
                probability,
                signal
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
            String signal
    ) {}

    public record MultiTimeframeResult(
            String symbol,
            StrategyResult shortTerm,
            StrategyResult longTerm,
            String reason
    ) {}
}
