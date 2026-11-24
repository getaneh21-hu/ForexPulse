
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.Forecast;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.repository.ForecastRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import org.springframework.stereotype.Service;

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

    // Get all forecasts
    public List<Forecast> getAllForecasts() {
        return forecastRepository.findAll();
    }

    // Get one forecast by ID
    public Forecast getForecastById(Long id) {
        return forecastRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Forecast not found with ID: " + id));
    }

    // Get forecasts for a currency pair
    public List<Forecast> getForecastsByInstrument(String symbol) {
        Instrument instrument = getInstrumentBySymbol(symbol);

        return forecastRepository
                .findByInstrumentOrderByGeneratedAtDesc(instrument);
    }

    // Get the latest forecast for a currency pair and timeframe
    public Forecast getLatestForecast(String symbol, String timeframe) {
        Instrument instrument = getInstrumentBySymbol(symbol);

        return forecastRepository
                .findFirstByInstrumentAndTimeframeOrderByGeneratedAtDesc(
                        instrument, timeframe.toUpperCase())
                .orElseThrow(() ->
                        new RuntimeException(
                                "No forecast found for " + symbol
                                        + " with timeframe " + timeframe));
    }

    // Delete a forecast
    public void deleteForecast(Long id) {
        Forecast forecast = getForecastById(id);
        forecastRepository.delete(forecast);
    }

    // Find an instrument by its symbol
    private Instrument getInstrumentBySymbol(String symbol) {
        return instrumentRepository.findBySymbolIgnoreCase(symbol)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Instrument not found: " + symbol));
    }
}
