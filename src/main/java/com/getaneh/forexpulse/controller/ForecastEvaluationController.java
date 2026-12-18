
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.dto.ForecastResponse;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.repository.ForecastRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/forecasts/evaluations")
public class ForecastEvaluationController {

    private static final String TARGET_SYMBOL = "XAU/USD";

    private final ForecastRepository forecastRepository;
    private final InstrumentRepository instrumentRepository;

    public ForecastEvaluationController(
            ForecastRepository forecastRepository,
            InstrumentRepository instrumentRepository) {

        this.forecastRepository = forecastRepository;
        this.instrumentRepository = instrumentRepository;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<ForecastResponse> getGoldForecastEvaluations(
            @RequestParam(defaultValue = "XAU/USD") String symbol) {

        if (symbol == null
                || !TARGET_SYMBOL.equalsIgnoreCase(symbol.trim())) {

            throw new IllegalArgumentException(
                    "Only XAU/USD (Gold) is enabled for current testing.");
        }

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(TARGET_SYMBOL)
                .orElseThrow(() -> new IllegalStateException(
                        "XAU/USD instrument not found."));

        return forecastRepository
                .findByInstrumentAndEvaluatedAtIsNotNullOrderByEvaluatedAtDesc(
                        instrument
                )
                .stream()
                .map(ForecastResponse::from)
                .toList();
    }
}
