
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.SentimentData;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SentimentRepository
        extends JpaRepository<SentimentData, Long> {

    // Find sentiment records for an instrument, newest first
    List<SentimentData>
    findByInstrumentOrderBySourceTimestampDesc(
            Instrument instrument);

    // Find the latest sentiment record for an instrument
    Optional<SentimentData>
    findFirstByInstrumentOrderBySourceTimestampDesc(
            Instrument instrument);
}
