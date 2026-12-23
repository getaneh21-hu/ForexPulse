
package com.getaneh.forexpulse.dto;

import com.getaneh.forexpulse.analysis.ForexPulseForecastingEngine;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public record MultiTimeframeForecastResponse(
        String symbol,
        ForecastSummary shortTerm,
        ForecastSummary longTerm,
        OffsetDateTime generatedAt
) {

    public static MultiTimeframeForecastResponse from(
            ForexPulseForecastingEngine.MultiTimeframeForecast forecast) {

        return new MultiTimeframeForecastResponse(
                forecast.symbol(),
                ForecastSummary.from(forecast.shortTerm()),
                ForecastSummary.from(forecast.longTerm()),
                forecast.generatedAt()
        );
    }

    public record ForecastSummary(
            String strategy,
            TimeframeSummary firstTimeframe,
            TimeframeSummary secondTimeframe,
            boolean directionAgreement,
            String predictedDirection,
            BigDecimal probability,
            String signal,
            boolean probabilityValidated,
            String reason
    ) {

        public static ForecastSummary from(
                ForexPulseForecastingEngine.ForecastPair pair) {

            return new ForecastSummary(
                    pair.strategy(),
                    TimeframeSummary.from(pair.firstTimeframe()),
                    TimeframeSummary.from(pair.secondTimeframe()),
                    pair.directionAgreement(),
                    pair.predictedDirection(),
                    pair.probability(),
                    pair.signal(),
                    pair.probabilityValidated(),
                    pair.reason()
            );
        }
    }

    public record TimeframeSummary(
            String timeframe,
            String predictedDirection,
            String strategy2Status,
            String strategy2Direction,
            boolean confirmsStrategy1,
            List<String> confirmedEvidence,
            String strategy2Reason,
            List<ForexPulseForecastingEngine.ContributingStrategy>
                    contributingStrategies
    ) {

        public static TimeframeSummary from(
                ForexPulseForecastingEngine.TimeframeForecast forecast) {

            ForexPulseForecastingEngine.Strategy2Decision decision =
                    forecast.strategy2Decision();

            return new TimeframeSummary(
                    forecast.timeframe(),
                    forecast.predictedDirection(),
                    decision.status(),
                    decision.direction(),
                    decision.confirmsStrategy1(),
                    decision.confirmedEvidence(),
                    decision.reason(),
                    forecast.contributingStrategies()
            );
        }
    }
}
