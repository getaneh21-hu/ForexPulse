
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.entity.DataSource;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;

public interface MarketPriceRepository
        extends JpaRepository<MarketPrice, Long> {

    List<MarketPrice> findByInstrumentOrderByCandleTimeDesc(
            Instrument instrument);

    List<MarketPrice>
    findByInstrumentAndTimeframeOrderByCandleTimeDesc(
            Instrument instrument,
            String timeframe);

    boolean existsByInstrumentAndDataSourceAndTimeframeAndCandleTime(
            Instrument instrument,
            DataSource dataSource,
            String timeframe,
            OffsetDateTime candleTime);

    List<MarketPrice>
    findByInstrumentAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            OffsetDateTime from,
            OffsetDateTime to);

    List<MarketPrice>
    findByInstrumentAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            String timeframe,
            OffsetDateTime from,
            OffsetDateTime to);

    // Retrieve candles from one specific provider only.
    List<MarketPrice>
    findByInstrumentAndDataSourceAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            DataSource dataSource,
            String timeframe,
            OffsetDateTime from,
            OffsetDateTime to);
}
