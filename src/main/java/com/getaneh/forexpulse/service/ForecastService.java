package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.dto.ForecastResponse;
import com.getaneh.forexpulse.entity.Forecast;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.repository.ForecastRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ForecastService {

    private final ForecastRepository forecastRepository;
    private final InstrumentRepository instrumentRepository;

    public ForecastService(
            ForecastRepository forecastRepository,
            InstrumentRepository instrumentRepository) {
        this.forecastRepository = forecastRepository;
        this.instrumentRepository = instrumentRepository;
    }

    @Transactional(readOnly = true)
    public List<ForecastResponse> getAllForecasts() {
        return forecastRepository.findAll()
                .stream()
                .map(ForecastResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ForecastResponse getForecastById(Long id) {
        Forecast forecast = forecastRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Forecast not found with ID: " + id));

        return ForecastResponse.from(forecast);
    }

    @Transactional(readOnly = true)
    public List<ForecastResponse> getForecastsByInstrument(String symbol) {
        Instrument instrument = getInstrumentBySymbol(symbol);

        return forecastRepository
                .findByInstrumentOrderByGeneratedAtDesc(instrument)
                .stream()
                .map(ForecastResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ForecastResponse getLatestForecast(
            String symbol, String timeframe) {

        Instrument instrument = getInstrumentBySymbol(symbol);

        Forecast forecast = forecastRepository
                .findFirstByInstrumentAndTimeframeOrderByGeneratedAtDesc(
                        instrument, timeframe.toUpperCase())
                .orElseThrow(() ->
                        new RuntimeException(
                                "No forecast found for " + symbol
                                        + " with timeframe " + timeframe));

        return ForecastResponse.from(forecast);
    }

    @Transactional
    public void deleteForecast(Long id) {
        Forecast forecast = forecastRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Forecast not found with ID: " + id));

        forecastRepository.delete(forecast);
    }

    private Instrument getInstrumentBySymbol(String symbol) {
        return instrumentRepository.findBySymbolIgnoreCase(symbol)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Instrument not found: " + symbol));
    }
}