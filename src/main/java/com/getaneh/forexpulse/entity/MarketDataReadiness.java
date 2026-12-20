
package com.getaneh.forexpulse.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Entity
@Table(
    name = "market_data_readiness",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_market_readiness_instrument_timeframe",
            columnNames = {"instrument_id", "timeframe"}
        )
    },
    indexes = {
        @Index(
            name = "idx_market_readiness_status",
            columnList = "readiness_status"
        )
    }
)
@Getter
@Setter
@NoArgsConstructor
public class MarketDataReadiness {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "instrument_id", nullable = false)
    private Instrument instrument;

    @NotBlank
    @Column(name = "timeframe", nullable = false, length = 10)
    private String timeframe;

    @NotBlank
    @Column(name = "readiness_status", nullable = false, length = 20)
    private String readinessStatus = "WAITING";

    @Column(name = "session_opened_at")
    private OffsetDateTime sessionOpenedAt;

    @Column(name = "last_qualifying_candle_time")
    private OffsetDateTime lastQualifyingCandleTime;

    @Column(name = "last_validated_at")
    private OffsetDateTime lastValidatedAt;

    @Column(name = "status_reason", length = 255)
    private String statusReason;

    @NotNull
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        updatedAt = OffsetDateTime.now(ZoneOffset.UTC);
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now(ZoneOffset.UTC);
    }
}
