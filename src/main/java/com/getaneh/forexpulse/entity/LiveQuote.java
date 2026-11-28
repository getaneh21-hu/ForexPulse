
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
    name = "live_quotes",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_live_quote_instrument_source",
            columnNames = {"instrument_id", "data_source_id"}
        )
    }
)
@Getter
@Setter
@NoArgsConstructor
public class LiveQuote {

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
    @DecimalMin("0.00000001")
    @Column(nullable = false, precision = 20, scale = 8)
    private BigDecimal bid;

    @NotNull
    @DecimalMin("0.00000001")
    @Column(nullable = false, precision = 20, scale = 8)
    private BigDecimal ask;

    @DecimalMin("0.00000000")
    @Column(name = "bid_size", precision = 24, scale = 8)
    private BigDecimal bidSize;

    @DecimalMin("0.00000000")
    @Column(name = "ask_size", precision = 24, scale = 8)
    private BigDecimal askSize;

    @NotNull
    @Column(name = "quote_time", nullable = false)
    private OffsetDateTime quoteTime;

    @NotNull
    @Column(name = "retrieved_at", nullable = false)
    private OffsetDateTime retrievedAt;
}
