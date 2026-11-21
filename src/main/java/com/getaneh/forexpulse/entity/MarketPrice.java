
package com.getaneh.forexpulse.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(
    name = "market_prices",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_market_price_source_candle",
            columnNames = {"instrument_id", "data_source_id", "timeframe", "candle_time"}
        )
    }
)
@Getter
@Setter
@NoArgsConstructor
public class MarketPrice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "instrument_id", nullable = false)
    private Instrument instrument;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "data_source_id", nullable = false)
    private DataSource dataSource;

    @NotNull
    @Column(nullable = false, length = 10)
    private String timeframe;

    @NotNull
    @Column(name = "candle_time", nullable = false)
    private OffsetDateTime candleTime;

    @NotNull
    @DecimalMin("0.00000001")
    @Column(nullable = false, precision = 20, scale = 8)
    private BigDecimal open;

    @NotNull
    @DecimalMin("0.00000001")
    @Column(nullable = false, precision = 20, scale = 8)
    private BigDecimal high;

    @NotNull
    @DecimalMin("0.00000001")
    @Column(nullable = false, precision = 20, scale = 8)
    private BigDecimal low;

    @NotNull
    @DecimalMin("0.00000001")
    @Column(nullable = false, precision = 20, scale = 8)
    private BigDecimal close;

    @Column(precision = 24, scale = 8)
    private BigDecimal volume;

    @NotNull
    @Column(name = "source_timestamp", nullable = false)
    private OffsetDateTime sourceTimestamp;

    @NotNull
    @Column(name = "retrieved_at", nullable = false)
    private OffsetDateTime retrievedAt;
}
