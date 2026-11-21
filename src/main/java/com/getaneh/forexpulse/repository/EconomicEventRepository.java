
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.EconomicEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;

public interface EconomicEventRepository
        extends JpaRepository<EconomicEvent, Long> {

    // Find upcoming events, earliest first
    List<EconomicEvent> findByEventTimeAfterOrderByEventTimeAsc(
            OffsetDateTime currentTime);

    // Find events by currency, earliest first
    List<EconomicEvent>
    findByCurrencyCodeIgnoreCaseOrderByEventTimeAsc(
            String currencyCode);

    // Find events by impact level, earliest first
    List<EconomicEvent>
    findByImpactLevelIgnoreCaseOrderByEventTimeAsc(
            String impactLevel);
}
