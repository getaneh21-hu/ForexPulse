
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface MarketPriceRepository
        extends JpaRepository<MarketPrice, Long> {

    // Original query: used by internal market-data services.
    List<MarketPrice> findByInstrumentOrderByCandleTimeDesc(
            Instrument instrument
    );

    // Paginated query: used by API services.
    List<MarketPrice> findByInstrumentOrderByCandleTimeDesc(
            Instrument instrument,
            Pageable pageable
    );

    // Original query: preserves existing MarketDataService functionality.
    List<MarketPrice> findByInstrumentAndTimeframeOrderByCandleTimeDesc(
            Instrument instrument,
            String timeframe
    );

    // Paginated query: prevents large API responses.
    List<MarketPrice> findByInstrumentAndTimeframeOrderByCandleTimeDesc(
            Instrument instrument,
            String timeframe,
            Pageable pageable
    );

    // Duplicate candle check.
    boolean existsByInstrumentAndDataSourceAndTimeframeAndCandleTime(
            Instrument instrument,
            DataSource dataSource,
            String timeframe,
            OffsetDateTime candleTime
    );

    // Find existing candle.
    Optional<MarketPrice>
    findByInstrumentAndDataSourceAndTimeframeAndCandleTime(
            Instrument instrument,
            DataSource dataSource,
            String timeframe,
            OffsetDateTime candleTime
    );

    // Original date-range query.
    List<MarketPrice>
    findByInstrumentAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            OffsetDateTime from,
            OffsetDateTime to
    );

    // Paginated date-range query.
    List<MarketPrice>
    findByInstrumentAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            OffsetDateTime from,
            OffsetDateTime to,
            Pageable pageable
    );

    // Date-range query with timeframe.
    List<MarketPrice>
    findByInstrumentAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            String timeframe,
            OffsetDateTime from,
            OffsetDateTime to
    );

    // Date-range query with data source and timeframe.
    List<MarketPrice>
    findByInstrumentAndDataSourceAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            DataSource dataSource,
            String timeframe,
            OffsetDateTime from,
            OffsetDateTime to
    );

    // Completed candles used by forecasting.
    @Query("""
        SELECT mp
        FROM MarketPrice mp
        WHERE mp.instrument = :instrument
          AND mp.timeframe = :timeframe
          AND mp.candleTime <= :completedBefore
        ORDER BY mp.candleTime DESC
        """)
    List<MarketPrice> findCompletedCandles(
            @Param("instrument") Instrument instrument,
            @Param("timeframe") String timeframe,
            @Param("completedBefore") OffsetDateTime completedBefore,
            Pageable pageable
    );
}
