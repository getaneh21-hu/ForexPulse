
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.service.InstrumentService;
import jakarta.validation.Valid;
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

    @GetMapping
    public List<Instrument> getAllInstruments(
            @RequestParam(defaultValue = "false") boolean activeOnly) {

        if (activeOnly) {
            return instrumentService.getActiveInstruments();
        }

        return instrumentService.getAllInstruments();
    }

    @GetMapping("/focused")
    public List<Instrument> getFocusedInstruments() {
        return instrumentService.getFocusedInstruments();
    }

    @GetMapping("/{id}")
    public Instrument getInstrumentById(@PathVariable Long id) {
        return instrumentService.getInstrumentById(id);
    }

    @PostMapping
    public ResponseEntity<Instrument> createInstrument(
            @Valid @RequestBody Instrument instrument) {

        Instrument created =
                instrumentService.createInstrument(instrument);

        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    public Instrument updateInstrument(
            @PathVariable Long id,
            @Valid @RequestBody Instrument instrument) {

        return instrumentService.updateInstrument(id, instrument);
    }

    @PatchMapping("/{id}/status")
    public Instrument updateInstrumentStatus(
            @PathVariable Long id,
            @RequestParam boolean active) {

        return instrumentService.updateInstrumentStatus(id, active);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteInstrument(@PathVariable Long id) {

        instrumentService.deleteInstrument(id);

        return ResponseEntity.noContent().build();
    }
}
