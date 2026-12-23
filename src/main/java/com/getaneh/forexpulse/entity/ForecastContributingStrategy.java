
package com.getaneh.forexpulse.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(
        name = "forecast_contributing_strategies",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_forecast_contributing_strategy",
                        columnNames = {"forecast_id", "strategy_id"}
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
public class ForecastContributingStrategy {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "forecast_id", nullable = false)
    private Forecast forecast;

    @NotBlank
    @Size(max = 100)
    @Column(name = "strategy_id", nullable = false, length = 100)
    private String strategyId;

    @NotBlank
    @Size(max = 150)
    @Column(name = "strategy_name", nullable = false, length = 150)
    private String strategyName;

    @NotBlank
    @Size(max = 10)
    @Column(name = "direction", nullable = false, length = 10)
    private String direction;

    @NotNull
    @DecimalMin("0.0001")
    @DecimalMax("100.0000")
    @Column(name = "confidence_score", nullable = false, precision = 7, scale = 4)
    private BigDecimal confidenceScore;

    @NotNull
    @Column(name = "confirmation_time", nullable = false)
    private OffsetDateTime confirmationTime;

    public ForecastContributingStrategy(
            String strategyId,
            String strategyName,
            String direction,
            BigDecimal confidenceScore,
            OffsetDateTime confirmationTime
    ) {
        this.strategyId = strategyId;
        this.strategyName = strategyName;
        this.direction = direction;
        this.confidenceScore = confidenceScore;
        this.confirmationTime = confirmationTime;
    }
}
