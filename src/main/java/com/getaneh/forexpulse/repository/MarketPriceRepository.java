
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;

public interface MarketPriceRepository
        extends JpaRepository<MarketPrice, Long> {

    // Find market prices for an instrument, newest first
    List<MarketPrice> findByInstrumentOrderByCandleTimeDesc(
            Instrument instrument);

    // Find prices for an instrument and timeframe, newest first
    List<MarketPrice>
    findByInstrumentAndTimeframeOrderByCandleTimeDesc(
            Instrument instrument,
            String timeframe);

    // Find prices within a date range, oldest first
    List<MarketPrice>
    findByInstrumentAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            OffsetDateTime from,
            OffsetDateTime to);
}
