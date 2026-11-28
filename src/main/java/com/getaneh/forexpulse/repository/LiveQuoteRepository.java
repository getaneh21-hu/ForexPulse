
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.LiveQuote;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LiveQuoteRepository
        extends JpaRepository<LiveQuote, Long> {

    Optional<LiveQuote> findByInstrumentAndDataSource(
            Instrument instrument,
            DataSource dataSource
    );

    List<LiveQuote> findByInstrument(Instrument instrument);

    List<LiveQuote> findAllByOrderByQuoteTimeDesc();
}
