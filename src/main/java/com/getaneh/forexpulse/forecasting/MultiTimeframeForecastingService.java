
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
                    "Instrument symbol is required.");
        }

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Instrument not found: " + normalizedSymbol));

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

    private StrategyResult mapStrategy(ForecastPair pair) {

        if (pair == null
                || pair.firstTimeframe() == null
                || pair.secondTimeframe() == null) {

            throw new IllegalStateException(
                    "Multi-timeframe analysis returned incomplete results.");
        }

        BigDecimal probability = pair.probability();

        // No trading signal without validated probability.
        String signal = "WAIT";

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
                probability,
                signal
        );
    }

    private String determineReason(
            StrategyResult shortTerm,
            StrategyResult longTerm) {

        if (shortTerm.agreement() && longTerm.agreement()) {
            return "BOTH_STRATEGIES_AGREE_BUT_PROBABILITY_IS_NOT_VALIDATED";
        }

        if (shortTerm.agreement()) {
            return "SHORT_TERM_AGREEMENT_LONG_TERM_CONFLICT";
        }

        if (longTerm.agreement()) {
            return "LONG_TERM_AGREEMENT_SHORT_TERM_CONFLICT";
        }

        return "TIMEFRAME_DIRECTIONS_DO_NOT_AGREE_OR_ARE_NEUTRAL";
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
