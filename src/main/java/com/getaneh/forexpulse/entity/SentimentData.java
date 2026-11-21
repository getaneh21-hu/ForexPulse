
package com.getaneh.forexpulse.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "sentiment_data")
@Getter
@Setter
@NoArgsConstructor
public class SentimentData {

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

    @DecimalMin("0.0000")
    @DecimalMax("100.0000")
    @Column(name = "long_percentage", precision = 7, scale = 4)
    private BigDecimal longPercentage;

    @DecimalMin("0.0000")
    @DecimalMax("100.0000")
    @Column(name = "short_percentage", precision = 7, scale = 4)
    private BigDecimal shortPercentage;

    @DecimalMin("0.0000")
    @Column(name = "long_short_ratio", precision = 12, scale = 4)
    private BigDecimal longShortRatio;

    @Column(name = "positioning_description", length = 100)
    private String positioningDescription;

    @NotNull
    @Column(name = "source_timestamp", nullable = false)
    private OffsetDateTime sourceTimestamp;

    @NotNull
    @Column(name = "retrieved_at", nullable = false)
    private OffsetDateTime retrievedAt;
}
