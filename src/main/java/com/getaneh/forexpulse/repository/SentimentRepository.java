
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.SentimentData;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SentimentRepository
        extends JpaRepository<SentimentData, Long> {

    // Fetch instrument and data source when retrieving all records
    @Override
    @EntityGraph(attributePaths = {"instrument", "dataSource"})
    List<SentimentData> findAll();

    // Find sentiment records for an instrument, newest first
    @EntityGraph(attributePaths = {"instrument", "dataSource"})
    List<SentimentData>
    findByInstrumentOrderBySourceTimestampDesc(
            Instrument instrument);

    // Find the latest sentiment record for an instrument
    @EntityGraph(attributePaths = {"instrument", "dataSource"})
    Optional<SentimentData>
    findFirstByInstrumentOrderBySourceTimestampDesc(
            Instrument instrument);
}
