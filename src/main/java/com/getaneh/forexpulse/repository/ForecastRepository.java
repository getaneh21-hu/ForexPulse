
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.Forecast;
import com.getaneh.forexpulse.entity.Instrument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface ForecastRepository extends JpaRepository<Forecast, Long> {

    List<Forecast> findByInstrumentOrderByGeneratedAtDesc(
            Instrument instrument
    );

    Optional<Forecast> findFirstByInstrumentAndTimeframeOrderByGeneratedAtDesc(
            Instrument instrument,
            String timeframe
    );

    boolean existsByInstrumentAndTimeframeAndGeneratedAtBetween(
            Instrument instrument,
            String timeframe,
            OffsetDateTime start,
            OffsetDateTime end
    );

    Optional<Forecast> findFirstByInstrumentAndTimeframeAndSourceCandleTime(
        Instrument instrument,
        String timeframe,
        OffsetDateTime sourceCandleTime
);

    // Prevent duplicate forecasts for the same completed market candle.
    boolean existsByInstrumentAndTimeframeAndSourceCandleTime(
            Instrument instrument,
            String timeframe,
            OffsetDateTime sourceCandleTime
    );

    List<Forecast> findByInstrumentAndEvaluatedAtIsNullAndTargetTimeLessThanEqualAndReferencePriceIsNotNullOrderByTargetTimeAsc(
            Instrument instrument,
            OffsetDateTime now
    );

    // Retrieve completed Gold forecast evaluations.
    List<Forecast> findByInstrumentAndEvaluatedAtIsNotNullOrderByEvaluatedAtDesc(
            Instrument instrument
    );
}
