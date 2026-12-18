
package com.getaneh.forexpulse.forecasting;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Forecast;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.repository.DataSourceRepository;
import com.getaneh.forexpulse.repository.ForecastRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class ForecastEvaluationService {

    private static final Logger log =
            LoggerFactory.getLogger(ForecastEvaluationService.class);

    private static final String TARGET_SYMBOL = "XAU/USD";

    private static final ZoneId NEW_YORK_ZONE =
            ZoneId.of("America/New_York");

    private static final Set<String> SUPPORTED_TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

    private final ForecastRepository forecastRepository;
    private final InstrumentRepository instrumentRepository;
    private final MarketPriceRepository marketPriceRepository;
    private final DataSourceRepository dataSourceRepository;

    public ForecastEvaluationService(
            ForecastRepository forecastRepository,
            InstrumentRepository instrumentRepository,
            MarketPriceRepository marketPriceRepository,
            DataSourceRepository dataSourceRepository) {

        this.forecastRepository = forecastRepository;
        this.instrumentRepository = instrumentRepository;
        this.marketPriceRepository = marketPriceRepository;
        this.dataSourceRepository = dataSourceRepository;
    }

    @Scheduled(
            fixedDelayString =
                    "${app.forecast-evaluation.interval-ms:60000}",
            initialDelayString =
                    "${app.forecast-evaluation.initial-delay-ms:30000}"
    )
    @Transactional
    public void evaluateDueForecasts() {

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(TARGET_SYMBOL)
                .orElse(null);

        if (instrument == null) {
            log.warn("Cannot evaluate forecasts: {} instrument not found.",
                    TARGET_SYMBOL);
            return;
        }

        OffsetDateTime now =
                OffsetDateTime.now(ZoneOffset.UTC);

        List<Forecast> pendingForecasts =
                forecastRepository
                        .findByInstrumentAndEvaluatedAtIsNullAndTargetTimeLessThanEqualAndReferencePriceIsNotNullOrderByTargetTimeAsc(
                                instrument,
                                now
                        );

        if (pendingForecasts.isEmpty()) {
            return;
        }

        int evaluated = 0;
        int pending = 0;

        for (Forecast forecast : pendingForecasts) {

            try {

                if (evaluateForecast(forecast, now)) {
                    evaluated++;
                } else {
                    pending++;
                }

            } catch (Exception exception) {

                pending++;

                log.error(
                        "Forecast evaluation failed. forecastId={}, timeframe={}",
                        forecast.getId(),
                        forecast.getTimeframe(),
                        exception
                );
            }
        }

        log.info(
                "Forecast evaluation cycle completed. evaluated={}, pending={}",
                evaluated,
                pending
        );
    }

    private boolean evaluateForecast(
            Forecast forecast,
            OffsetDateTime now) {

        String timeframe =
                forecast.getTimeframe()
                        .trim()
                        .toUpperCase(Locale.ROOT);

        if (!SUPPORTED_TIMEFRAMES.contains(timeframe)) {
            log.warn(
                    "Unsupported forecast timeframe. forecastId={}, timeframe={}",
                    forecast.getId(),
                    timeframe
            );
            return false;
        }

        DataSource dataSource =
                getEvaluationDataSource(timeframe);

        OffsetDateTime candleTime =
                getTargetCandleStart(
                        forecast.getTargetTime(),
                        timeframe
                );

        MarketPrice actualCandle =
                marketPriceRepository
                        .findByInstrumentAndDataSourceAndTimeframeAndCandleTime(
                                forecast.getInstrument(),
                                dataSource,
                                timeframe,
                                candleTime
                        )
                        .orElse(null);

        if (actualCandle == null) {
            return false;
        }

        BigDecimal referencePrice =
                forecast.getReferencePrice();

        BigDecimal actualPrice =
                actualCandle.getClose();

        if (referencePrice == null
                || actualPrice == null
                || referencePrice.signum() <= 0
                || actualPrice.signum() <= 0) {
            return false;
        }

        int comparison =
                actualPrice.compareTo(referencePrice);

        String actualDirection;

        if (comparison > 0) {
            actualDirection = "UP";
        } else if (comparison < 0) {
            actualDirection = "DOWN";
        } else {
            actualDirection = "NEUTRAL";
        }

        String predictedDirection =
                forecast.getPredictedDirection() == null
                        ? "NEUTRAL"
                        : forecast.getPredictedDirection()
                                .trim()
                                .toUpperCase(Locale.ROOT);

        forecast.setActualPrice(actualPrice);
        forecast.setActualDirection(actualDirection);

        // Database accepts only CORRECT and INCORRECT.
        // Neutral forecasts are recorded without a result classification.
        if ("NEUTRAL".equals(predictedDirection)) {

            forecast.setEvaluationResult(null);

        } else if (predictedDirection.equals(actualDirection)) {

            forecast.setEvaluationResult("CORRECT");

        } else {

            forecast.setEvaluationResult("INCORRECT");
        }

        // Mark evaluated so the same neutral forecast is not processed again.
        forecast.setEvaluatedAt(now);

        forecastRepository.save(forecast);

        log.info(
                "Forecast evaluated. id={}, timeframe={}, predicted={}, actual={}, result={}",
                forecast.getId(),
                timeframe,
                predictedDirection,
                actualDirection,
                forecast.getEvaluationResult()
        );

        return true;
    }

    private DataSource getEvaluationDataSource(String timeframe) {

        String providerKey =
                switch (timeframe) {
                    case "15M", "1H" -> "siftingio";
                    case "4H", "1D" -> "forexpulse_derived";
                    default -> throw new IllegalArgumentException(
                            "Unsupported timeframe: " + timeframe);
                };

        return dataSourceRepository
                .findByProviderKey(providerKey)
                .orElseThrow(() -> new IllegalStateException(
                        "Evaluation data source not found: " + providerKey));
    }

    private OffsetDateTime getTargetCandleStart(
            OffsetDateTime targetTime,
            String timeframe) {

        OffsetDateTime utcTarget =
                targetTime.withOffsetSameInstant(ZoneOffset.UTC);

        return switch (timeframe) {

            case "15M" -> utcTarget.minusMinutes(15);

            case "1H" -> utcTarget.minusHours(1);

            case "4H" -> utcTarget.minusHours(4);

            case "1D" -> utcTarget
                    .atZoneSameInstant(NEW_YORK_ZONE)
                    .minusDays(1)
                    .toInstant()
                    .atOffset(ZoneOffset.UTC);

            default -> throw new IllegalArgumentException(
                    "Unsupported timeframe: " + timeframe);
        };
    }
}
