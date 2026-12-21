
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

    // Raw instrument queries: intentionally include all providers.
    List<MarketPrice> findByInstrumentOrderByCandleTimeDesc(
            Instrument instrument
    );

    List<MarketPrice> findByInstrumentOrderByCandleTimeDesc(
            Instrument instrument,
            Pageable pageable
    );

    // Timeframe-specific queries use the canonical provider.
    @Query("""
        SELECT mp
        FROM MarketPrice mp
        WHERE mp.instrument = :instrument
          AND mp.timeframe = :timeframe
          AND (
                (:timeframe IN ('15M', '1H')
                    AND mp.dataSource.providerKey = 'siftingio')
                OR
                (:timeframe IN ('4H', '1D')
                    AND mp.dataSource.providerKey = 'forexpulse_derived')
          )
        ORDER BY mp.candleTime DESC
        """)
    List<MarketPrice> findByInstrumentAndTimeframeOrderByCandleTimeDesc(
            @Param("instrument") Instrument instrument,
            @Param("timeframe") String timeframe
    );

    @Query("""
        SELECT mp
        FROM MarketPrice mp
        WHERE mp.instrument = :instrument
          AND mp.timeframe = :timeframe
          AND (
                (:timeframe IN ('15M', '1H')
                    AND mp.dataSource.providerKey = 'siftingio')
                OR
                (:timeframe IN ('4H', '1D')
                    AND mp.dataSource.providerKey = 'forexpulse_derived')
          )
        ORDER BY mp.candleTime DESC
        """)
    List<MarketPrice> findByInstrumentAndTimeframeOrderByCandleTimeDesc(
            @Param("instrument") Instrument instrument,
            @Param("timeframe") String timeframe,
            Pageable pageable
    );

    boolean existsByInstrumentAndDataSourceAndTimeframeAndCandleTime(
            Instrument instrument,
            DataSource dataSource,
            String timeframe,
            OffsetDateTime candleTime
    );

    Optional<MarketPrice>
    findByInstrumentAndDataSourceAndTimeframeAndCandleTime(
            Instrument instrument,
            DataSource dataSource,
            String timeframe,
            OffsetDateTime candleTime
    );

    // Explicit provider queries for ingestion and aggregation.
    List<MarketPrice>
    findByInstrumentAndDataSourceAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            DataSource dataSource,
            String timeframe,
            OffsetDateTime from,
            OffsetDateTime to
    );

    // Raw date-range queries: intentionally include all providers.
    List<MarketPrice>
    findByInstrumentAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            OffsetDateTime from,
            OffsetDateTime to
    );

    List<MarketPrice>
    findByInstrumentAndCandleTimeBetweenOrderByCandleTimeAsc(
            Instrument instrument,
            OffsetDateTime from,
            OffsetDateTime to,
            Pageable pageable
    );

    // Timeframe-specific date-range queries use the canonical provider.
    @Query("""
        SELECT mp
        FROM MarketPrice mp
        WHERE mp.instrument = :instrument
          AND mp.timeframe = :timeframe
          AND mp.candleTime BETWEEN :from AND :to
          AND (
                (:timeframe IN ('15M', '1H')
                    AND mp.dataSource.providerKey = 'siftingio')
                OR
                (:timeframe IN ('4H', '1D')
                    AND mp.dataSource.providerKey = 'forexpulse_derived')
          )
        ORDER BY mp.candleTime ASC
        """)
    List<MarketPrice>
    findByInstrumentAndTimeframeAndCandleTimeBetweenOrderByCandleTimeAsc(
            @Param("instrument") Instrument instrument,
            @Param("timeframe") String timeframe,
            @Param("from") OffsetDateTime from,
            @Param("to") OffsetDateTime to
    );

    // Completed candles from the canonical provider only.
    @Query("""
        SELECT mp
        FROM MarketPrice mp
        WHERE mp.instrument = :instrument
          AND mp.timeframe = :timeframe
          AND mp.candleTime <= :completedBefore
          AND (
                (:timeframe IN ('15M', '1H')
                    AND mp.dataSource.providerKey = 'siftingio')
                OR
                (:timeframe IN ('4H', '1D')
                    AND mp.dataSource.providerKey = 'forexpulse_derived')
          )
        ORDER BY mp.candleTime DESC
        """)
    List<MarketPrice> findCompletedCandles(
            @Param("instrument") Instrument instrument,
            @Param("timeframe") String timeframe,
            @Param("completedBefore") OffsetDateTime completedBefore,
            Pageable pageable
    );
}
