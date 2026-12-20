package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.MarketDataReadiness;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MarketDataReadinessRepository
        extends JpaRepository<MarketDataReadiness, Long> {

    Optional<MarketDataReadiness> findByInstrument_IdAndTimeframe(
            Long instrumentId,
            String timeframe
    );

    List<MarketDataReadiness> findAllByInstrument_IdOrderByTimeframeAsc(
            Long instrumentId
    );
}