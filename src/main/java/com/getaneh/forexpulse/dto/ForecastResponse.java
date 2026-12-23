
package com.getaneh.forexpulse.dto;

import com.getaneh.forexpulse.entity.Forecast;
import com.getaneh.forexpulse.entity.ForecastContributingStrategy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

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
        OffsetDateTime evaluatedAt,
        List<ContributingStrategyResponse> contributingStrategies
) {

    public static ForecastResponse from(Forecast forecast) {

        List<ContributingStrategyResponse> strategies =
                forecast.getContributingStrategies()
                        .stream()
                        .map(ContributingStrategyResponse::from)
                        .toList();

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
                forecast.getEvaluatedAt(),
                strategies
        );
    }

    public record ContributingStrategyResponse(
            String strategyId,
            String strategyName,
            String direction,
            BigDecimal confidenceScore,
            OffsetDateTime confirmationTime
    ) {

        public static ContributingStrategyResponse from(
                ForecastContributingStrategy strategy) {

            return new ContributingStrategyResponse(
                    strategy.getStrategyId(),
                    strategy.getStrategyName(),
                    strategy.getDirection(),
                    strategy.getConfidenceScore(),
                    strategy.getConfirmationTime()
            );
        }
    }
}
