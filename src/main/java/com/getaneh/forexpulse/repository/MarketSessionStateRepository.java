
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.MarketSessionState;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MarketSessionStateRepository
        extends JpaRepository<MarketSessionState, Long> {

    Optional<MarketSessionState> findByInstrument_Id(Long instrumentId);
}
