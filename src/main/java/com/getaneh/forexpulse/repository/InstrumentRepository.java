
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.Instrument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InstrumentRepository
        extends JpaRepository<Instrument, Long> {

    List<Instrument> findByActiveTrue();

    List<Instrument> findByActiveTrueAndSymbolIn(
            List<String> symbols);

    Optional<Instrument> findBySymbolIgnoreCase(String symbol);

    boolean existsBySymbolIgnoreCase(String symbol);
}
