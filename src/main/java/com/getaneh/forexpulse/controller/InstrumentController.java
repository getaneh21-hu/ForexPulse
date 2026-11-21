
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.service.InstrumentService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/instruments")
public class InstrumentController {

    private final InstrumentService instrumentService;

    public InstrumentController(InstrumentService instrumentService) {
        this.instrumentService = instrumentService;
    }

    // Get all instruments or active instruments only
    @GetMapping
    public List<Instrument> getAllInstruments(
            @RequestParam(defaultValue = "false") boolean activeOnly) {

        if (activeOnly) {
            return instrumentService.getActiveInstruments();
        }

        return instrumentService.getAllInstruments();
    }

    // Get one instrument by ID
    @GetMapping("/{id}")
    public Instrument getInstrumentById(@PathVariable Long id) {
        return instrumentService.getInstrumentById(id);
    }

    // Register a new instrument
    @PostMapping
    public ResponseEntity<Instrument> createInstrument(
            @RequestBody Instrument instrument) {

        Instrument created =
                instrumentService.createInstrument(instrument);

        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    // Delete an instrument when it has no related records
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteInstrument(@PathVariable Long id) {

    instrumentService.deleteInstrument(id);

    return ResponseEntity.noContent().build();
}
    // Update an existing instrument
    @PutMapping("/{id}")
    public Instrument updateInstrument(
            @PathVariable Long id,
            @RequestBody Instrument instrument) {

        return instrumentService.updateInstrument(id, instrument);
    }

    // Activate or deactivate an instrument
    @PatchMapping("/{id}/status")
    public Instrument updateInstrumentStatus(
            @PathVariable Long id,
            @RequestParam boolean active) {

        return instrumentService.updateInstrumentStatus(id, active);
    }
}
