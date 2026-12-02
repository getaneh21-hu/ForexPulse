
package com.getaneh.forexpulse.repository;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface MarketPriceRepository extends JpaRepository<MarketPrice, Long> {

    List<MarketPrice> findByInstrumentOrderByCandleTimeDesc(Instrument instrument);

    List<MarketPrice> findByInstrumentAndTimeframeOrderByCandleTimeDesc(
            Instrument instrument,
            String timeframe
    );

    boolean existsByInstrumentAndDataSourceAndTimeframeAndCandleTime(
            Instrument instrument,
            DataSource dataSource,
            String timeframe,
            OffsetDateTime candleTime
    );

    Optional<MarketPrice> findByInstrumentAndDataSourceAndTimeframeAndCandleTime(
            Instrument instrument,
            DataSource dataSource,
            String timeframe,
            OffsetDateTime candleTime
    );

    List<MarketPrice> findByInstrumentAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            OffsetDateTime from,
            OffsetDateTime to
    );

    List<MarketPrice> findByInstrumentAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            String timeframe,
            OffsetDateTime from,
            OffsetDateTime to
    );

    List<MarketPrice> findByInstrumentAndDataSourceAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            DataSource dataSource,
            String timeframe,
            OffsetDateTime from,
            OffsetDateTime to
    );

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
