
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.Forecast;
import com.getaneh.forexpulse.entity.Instrument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ForecastRepository
        extends JpaRepository<Forecast, Long> {

    // Find all forecasts for an instrument, newest first
    List<Forecast> findByInstrumentOrderByGeneratedAtDesc(
            Instrument instrument);

    // Find the latest forecast for an instrument and timeframe
    Optional<Forecast>
    findFirstByInstrumentAndTimeframeOrderByGeneratedAtDesc(
            Instrument instrument,
            String timeframe);
}
