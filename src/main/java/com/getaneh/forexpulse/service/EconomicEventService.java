
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.EconomicEvent;
import com.getaneh.forexpulse.repository.EconomicEventRepository;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

@Service
public class EconomicEventService {

    private final EconomicEventRepository economicEventRepository;

    public EconomicEventService(
            EconomicEventRepository economicEventRepository) {
        this.economicEventRepository = economicEventRepository;
    }

    // Get all economic events
    public List<EconomicEvent> getAllEvents() {
        return economicEventRepository.findAll();
    }

    // Get upcoming economic events
    public List<EconomicEvent> getUpcomingEvents() {
        return economicEventRepository
                .findByEventTimeAfterOrderByEventTimeAsc(
                        OffsetDateTime.now());
    }

    // Get economic events by currency
    public List<EconomicEvent> getEventsByCurrency(String currencyCode) {
        return economicEventRepository
                .findByCurrencyCodeIgnoreCaseOrderByEventTimeAsc(
                        currencyCode);
    }

    // Get economic events by impact level
    public List<EconomicEvent> getEventsByImpact(String impactLevel) {
        return economicEventRepository
                .findByImpactLevelIgnoreCaseOrderByEventTimeAsc(
                        impactLevel);
    }

    // Save an economic event received from a provider
    public EconomicEvent createEvent(EconomicEvent event) {
        if (event.getId() != null) {
            throw new IllegalArgumentException(
                    "A new economic event must not contain an ID.");
        }

        return economicEventRepository.save(event);
    }

    // Delete an incorrect economic event
    public void deleteEvent(Long id) {
        EconomicEvent event = economicEventRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Economic event not found with ID: " + id));

        economicEventRepository.delete(event);
    }
}
