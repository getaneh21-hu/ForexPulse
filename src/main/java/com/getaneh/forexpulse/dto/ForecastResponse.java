package com.getaneh.forexpulse.dto;

import com.getaneh.forexpulse.entity.Forecast;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record ForecastResponse(
        Long id,
        Long instrumentId,
        String instrumentSymbol,
        String timeframe,
        BigDecimal predictedPrice,
        String predictedDirection,
        String signal,
        BigDecimal confidenceScore,
        String modelName,
        String modelVersion,
        OffsetDateTime generatedAt,
        OffsetDateTime targetTime,
        BigDecimal referencePrice,
        BigDecimal actualPrice,
        String actualDirection,
        String evaluationResult,
        OffsetDateTime evaluatedAt
) {
    public static ForecastResponse from(Forecast forecast) {
        return new ForecastResponse(
                forecast.getId(),
                forecast.getInstrument().getId(),
                forecast.getInstrument().getSymbol(),
                forecast.getTimeframe(),
                forecast.getPredictedPrice(),
                forecast.getPredictedDirection(),
                forecast.getSignal(),
                forecast.getConfidenceScore(),
                forecast.getModelName(),
                forecast.getModelVersion(),
                forecast.getGeneratedAt(),
                forecast.getTargetTime(),
                forecast.getReferencePrice(),
                forecast.getActualPrice(),
                forecast.getActualDirection(),
                forecast.getEvaluationResult(),
                forecast.getEvaluatedAt()
        );
    }
}