
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.entity.EconomicEvent;
import com.getaneh.forexpulse.service.EconomicEventService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/economic-events")
public class EconomicEventController {

    private final EconomicEventService economicEventService;

    public EconomicEventController(
            EconomicEventService economicEventService) {
        this.economicEventService = economicEventService;
    }

    // Get all economic events
    @GetMapping
    public List<EconomicEvent> getAllEvents() {
        return economicEventService.getAllEvents();
    }

    // Get upcoming economic events
    @GetMapping("/upcoming")
    public List<EconomicEvent> getUpcomingEvents() {
        return economicEventService.getUpcomingEvents();
    }

    // Get events by currency
    @GetMapping("/currency/{currencyCode}")
    public List<EconomicEvent> getEventsByCurrency(
            @PathVariable String currencyCode) {
        return economicEventService.getEventsByCurrency(currencyCode);
    }

    // Get events by impact level
    @GetMapping("/impact/{impactLevel}")
    public List<EconomicEvent> getEventsByImpact(
            @PathVariable String impactLevel) {
        return economicEventService.getEventsByImpact(impactLevel);
    }

    // Add an economic event
    @PostMapping
    public ResponseEntity<EconomicEvent> createEvent(
            @Valid @RequestBody EconomicEvent event) {

        EconomicEvent createdEvent =
                economicEventService.createEvent(event);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(createdEvent);
    }

    // Delete an incorrect economic event
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteEvent(@PathVariable Long id) {

        economicEventService.deleteEvent(id);

        return ResponseEntity.noContent().build();
    }
}
