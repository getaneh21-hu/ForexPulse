
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class InstrumentService {

    private final InstrumentRepository instrumentRepository;

    public InstrumentService(InstrumentRepository instrumentRepository) {
        this.instrumentRepository = instrumentRepository;
    }

    // Get all instruments
    public List<Instrument> getAllInstruments() {
        return instrumentRepository.findAll();
    }

    // Get only active instruments
    public List<Instrument> getActiveInstruments() {
        return instrumentRepository.findByActiveTrue();
    }

    // Get an instrument by ID
    public Instrument getInstrumentById(Long id) {
        return instrumentRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException("Instrument not found with ID: " + id));
    }

    // Create a new instrument
    public Instrument createInstrument(Instrument instrument) {
        instrument.setId(null);
        return instrumentRepository.save(instrument);
    }

    // Update an existing instrument
    @Transactional
    public Instrument updateInstrument(Long id, Instrument updatedInstrument) {
        Instrument existingInstrument = getInstrumentById(id);

        existingInstrument.setSymbol(updatedInstrument.getSymbol());
        existingInstrument.setDisplayName(updatedInstrument.getDisplayName());
        existingInstrument.setBaseCurrency(updatedInstrument.getBaseCurrency());
        existingInstrument.setQuoteCurrency(updatedInstrument.getQuoteCurrency());
        existingInstrument.setAssetClass(updatedInstrument.getAssetClass());

        return instrumentRepository.save(existingInstrument);
    }

    // Activate or deactivate an instrument
    @Transactional
    public Instrument updateInstrumentStatus(Long id, boolean active) {
        Instrument instrument = getInstrumentById(id);
        instrument.setActive(active);

        return instrumentRepository.save(instrument);
    }

    // Delete an instrument
    public void deleteInstrument(Long id) {
        Instrument instrument = getInstrumentById(id);
        instrumentRepository.delete(instrument);
    }
}
