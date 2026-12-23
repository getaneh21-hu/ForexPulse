
package com.getaneh.forexpulse.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "forecasts")
@Getter
@Setter
@NoArgsConstructor
public class Forecast {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "instrument_id", nullable = false)
    private Instrument instrument;

    @NotBlank
    @Column(nullable = false, length = 10)
    private String timeframe;

    // Null until a validated price-target model is available.
    @DecimalMin("0.00000001")
    @Column(
            name = "predicted_price",
            nullable = true,
            precision = 20,
            scale = 8
    )
    private BigDecimal predictedPrice;

    @NotBlank
    @Column(name = "predicted_direction", nullable = false, length = 10)
    private String predictedDirection;

    @NotBlank
    @Column(name = "signal", nullable = false, length = 10)
    private String signal;

    @DecimalMin("0.0000")
    @DecimalMax("100.0000")
    @Column(name = "confidence_score", precision = 7, scale = 4)
    private BigDecimal confidenceScore;

    @NotBlank
    @Column(name = "model_name", nullable = false, length = 100)
    private String modelName;

    @Column(name = "model_version", length = 50)
    private String modelVersion;

    @NotNull
    @Column(name = "generated_at", nullable = false)
    private OffsetDateTime generatedAt;

    @NotNull
    @Column(name = "target_time", nullable = false)
    private OffsetDateTime targetTime;

    // Opening timestamp of the completed market candle used for analysis.
    @Column(name = "source_candle_time")
    private OffsetDateTime sourceCandleTime;

    // Market price at forecast generation.
    @DecimalMin("0.00000001")
    @Column(name = "reference_price", precision = 20, scale = 8)
    private BigDecimal referencePrice;

    @DecimalMin("0.00000001")
    @Column(name = "actual_price", precision = 20, scale = 8)
    private BigDecimal actualPrice;

    @Column(name = "actual_direction", length = 10)
    private String actualDirection;

    @Column(name = "evaluation_result", length = 30)
    private String evaluationResult;

    @Column(name = "evaluated_at")
    private OffsetDateTime evaluatedAt;

    @OneToMany(
            mappedBy = "forecast",
            cascade = CascadeType.ALL,
            orphanRemoval = true
    )
    @OrderBy("id ASC")
    private List<ForecastContributingStrategy> contributingStrategies =
            new ArrayList<>();

    public void addContributingStrategy(
            ForecastContributingStrategy strategy) {

        if (strategy == null) {
            throw new IllegalArgumentException(
                    "Contributing strategy cannot be null.");
        }

        contributingStrategies.add(strategy);
        strategy.setForecast(this);
    }
}
