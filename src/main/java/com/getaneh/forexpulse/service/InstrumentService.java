
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.exception.ResourceNotFoundException;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
public class InstrumentService {

    private final InstrumentRepository instrumentRepository;

    public InstrumentService(InstrumentRepository instrumentRepository) {
        this.instrumentRepository = instrumentRepository;
    }

    public List<Instrument> getAllInstruments() {
        return instrumentRepository.findAll();
    }

    public List<Instrument> getActiveInstruments() {
        return instrumentRepository.findByActiveTrue();
    }

    public List<Instrument> getFocusedInstruments() {
        return instrumentRepository.findByActiveTrueAndSymbolIn(
                List.of("XAU/USD", "GBP/USD")
        );
    }

    public Instrument getInstrumentById(Long id) {
        return instrumentRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Instrument not found with ID: " + id));
    }

    @Transactional
    public Instrument createInstrument(Instrument instrument) {

        instrument.setId(null);

        String symbol = normalizeSymbol(instrument.getSymbol());

        if (instrumentRepository.existsBySymbolIgnoreCase(symbol)) {
            throw new IllegalArgumentException(
                    "Instrument already exists: " + symbol);
        }

        instrument.setSymbol(symbol);
        instrument.setBaseCurrency(
                normalizeCurrency(instrument.getBaseCurrency()));
        instrument.setQuoteCurrency(
                normalizeCurrency(instrument.getQuoteCurrency()));

        return instrumentRepository.save(instrument);
    }

    @Transactional
    public Instrument updateInstrument(
            Long id, Instrument updatedInstrument) {

        Instrument existingInstrument = getInstrumentById(id);

        String symbol = normalizeSymbol(updatedInstrument.getSymbol());

        if (instrumentRepository.existsBySymbolIgnoreCase(symbol)
                && !existingInstrument.getSymbol().equalsIgnoreCase(symbol)) {
            throw new IllegalArgumentException(
                    "Instrument symbol already exists: " + symbol);
        }

        existingInstrument.setSymbol(symbol);
        existingInstrument.setDisplayName(
                updatedInstrument.getDisplayName());
        existingInstrument.setBaseCurrency(
                normalizeCurrency(updatedInstrument.getBaseCurrency()));
        existingInstrument.setQuoteCurrency(
                normalizeCurrency(updatedInstrument.getQuoteCurrency()));
        existingInstrument.setAssetClass(
                updatedInstrument.getAssetClass());

        return instrumentRepository.save(existingInstrument);
    }

    @Transactional
    public Instrument updateInstrumentStatus(Long id, boolean active) {
        Instrument instrument = getInstrumentById(id);
        instrument.setActive(active);
        return instrumentRepository.save(instrument);
    }

    @Transactional
    public void deleteInstrument(Long id) {
        Instrument instrument = getInstrumentById(id);
        instrumentRepository.delete(instrument);
    }

    private String normalizeSymbol(String symbol) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        String normalized = symbol.trim()
                .toUpperCase(Locale.ROOT)
                .replace("/", "");

        if (normalized.length() != 6) {
            throw new IllegalArgumentException(
                    "Instrument symbol must contain two 3-letter codes.");
        }

        return normalized.substring(0, 3)
                + "/" + normalized.substring(3);
    }

    private String normalizeCurrency(String currency) {

        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException(
                    "Currency code is required.");
        }

        String normalized = currency.trim().toUpperCase(Locale.ROOT);

        if (!normalized.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException(
                    "Currency code must contain exactly three letters.");
        }

        return normalized;
    }
}
