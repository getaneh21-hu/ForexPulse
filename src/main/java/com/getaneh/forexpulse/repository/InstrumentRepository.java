
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.Instrument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InstrumentRepository extends JpaRepository<Instrument, Long> {

    // Find all active instruments
    List<Instrument> findByActiveTrue();

    // Find an instrument by symbol, ignoring letter case
    Optional<Instrument> findBySymbolIgnoreCase(String symbol);
}
