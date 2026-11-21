
package com.getaneh.forexpulse.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

@Entity
@Table(name = "economic_events")
@Getter
@Setter
@NoArgsConstructor
public class EconomicEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    @Column(name = "event_name", nullable = false, length = 200)
    private String eventName;

    @NotBlank
    @Column(name = "country_code", nullable = false, length = 3)
    private String countryCode;

    @Column(name = "currency_code", length = 3)
    private String currencyCode;

    @NotBlank
    @Column(name = "impact_level", nullable = false, length = 20)
    private String impactLevel;

    @Column(name = "previous_value", length = 50)
    private String previousValue;

    @Column(name = "forecast_value", length = 50)
    private String forecastValue;

    @Column(name = "actual_value", length = 50)
    private String actualValue;

    @NotNull
    @Column(name = "event_time", nullable = false)
    private OffsetDateTime eventTime;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "data_source_id", nullable = false)
    private DataSource dataSource;

    @Column(name = "source_timestamp")
    private OffsetDateTime sourceTimestamp;

    @NotNull
    @Column(name = "retrieved_at", nullable = false)
    private OffsetDateTime retrievedAt;
}
