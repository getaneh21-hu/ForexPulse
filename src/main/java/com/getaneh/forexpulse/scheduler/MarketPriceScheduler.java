
package com.getaneh.forexpulse.scheduler;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.forecasting.ForecastingService;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.service.MarketDataIngestionResult;
import com.getaneh.forexpulse.service.MarketPriceIngestionService;
import com.getaneh.forexpulse.service.TimeframeAggregationService;
import com.getaneh.forexpulse.service.TimeframeAggregationService.AggregationResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Component
public class MarketPriceScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(MarketPriceScheduler.class);

    private static final String TARGET_SYMBOL = "XAU/USD";

    private final InstrumentRepository instrumentRepository;
    private final MarketPriceIngestionService ingestionService;
    private final TimeframeAggregationService aggregationService;
    private final ForecastingService forecastingService;

    public MarketPriceScheduler(
            InstrumentRepository instrumentRepository,
            MarketPriceIngestionService ingestionService,
            TimeframeAggregationService aggregationService,
            ForecastingService forecastingService) {

        this.instrumentRepository = instrumentRepository;
        this.ingestionService = ingestionService;
        this.aggregationService = aggregationService;
        this.forecastingService = forecastingService;
    }

    /**
     * 15M:
     * - Collect provider candles every 5 minutes.
     * - Ask ForecastingService to process the latest valid
     *   completed candle after successful ingestion.
     * - ForecastingService prevents duplicate forecasts
     *   using the source candle timestamp.
     */
    @Scheduled(
            fixedDelayString = "${app.market-data.interval-ms:300000}"
    )
    public void updateMarketPrices() {

        LocalDate endDate = LocalDate.now(ZoneOffset.UTC);
        LocalDate startDate = endDate.minusDays(2);

        log.info("Starting automatic XAU/USD 15M data update.");

        for (Instrument instrument :
                instrumentRepository.findByActiveTrue()) {

            String symbol = instrument.getSymbol();

            if (!TARGET_SYMBOL.equalsIgnoreCase(symbol)) {
                continue;
            }

            try {
                MarketDataIngestionResult result =
                        ingestionService.importHistoricalCandlesWithResult(
                                symbol,
                                startDate.toString(),
                                endDate.toString(),
                                "15M"
                        );

                log.info(
                        "15M ingestion: symbol={}, returned={}, inserted={}, updated={}, unchanged={}, latestCandle={}, latestChanged={}",
                        symbol,
                        result.providerReturned(),
                        result.inserted(),
                        result.updated(),
                        result.unchanged(),
                        result.latestCandleTime(),
                        result.latestChangedCandleTime()
                );

                /*
                 * Do not require the latest changed candle to be
                 * completed. ForecastingService independently finds
                 * the latest valid completed candle and checks whether
                 * a forecast for that candle already exists.
                 */
                forecastingService.generateForecast(
                        symbol,
                        "15M"
                );

                log.info(
                        "15M forecast processing completed for {}.",
                        symbol
                );

            } catch (Exception exception) {

                log.error(
                        "15M market-data update or forecast processing failed for {}.",
                        symbol,
                        exception
                );
            }
        }

        log.info("Automatic 15M update cycle completed.");
    }

    /**
     * 1H:
     * - Collect provider candles every hour.
     * - Use 1H candles only as input for 4H aggregation.
     * - Do not generate 1H forecasts.
     *
     * 4H:
     * - Aggregate completed 1H candles.
     * - Ask ForecastingService to process the latest valid
     *   completed 4H candle after successful aggregation.
     * - ForecastingService prevents duplicate forecasts
     *   using the source candle timestamp.
     *
     * 1D:
     * - Daily aggregation and forecasting remain disabled.
     */
    @Scheduled(
            fixedDelayString = "${app.market-data.hourly-interval-ms:3600000}",
            initialDelayString = "${app.market-data.hourly-initial-delay-ms:60000}"
    )
    public void updateHourlyMarketPrices() {

        LocalDate endDate = LocalDate.now(ZoneOffset.UTC);
        LocalDate startDate = endDate.minusDays(2);

        OffsetDateTime from =
                startDate.atStartOfDay()
                        .atOffset(ZoneOffset.UTC);

        OffsetDateTime to =
                endDate.plusDays(1)
                        .atStartOfDay()
                        .atOffset(ZoneOffset.UTC)
                        .minusNanos(1);

        log.info(
                "Starting automatic XAU/USD 1H collection and 4H aggregation."
        );

        for (Instrument instrument :
                instrumentRepository.findByActiveTrue()) {

            String symbol = instrument.getSymbol();

            if (!TARGET_SYMBOL.equalsIgnoreCase(symbol)) {
                continue;
            }

            /*
             * Step 1: Import 1H provider candles.
             *
             * 1H forecasting is intentionally disabled.
             */
            boolean hourlyIngestionSucceeded = false;

            try {
                MarketDataIngestionResult hourlyResult =
                        ingestionService.importHistoricalCandlesWithResult(
                                symbol,
                                startDate.toString(),
                                endDate.toString(),
                                "1H"
                        );

                log.info(
                        "1H ingestion: symbol={}, returned={}, inserted={}, updated={}, unchanged={}",
                        symbol,
                        hourlyResult.providerReturned(),
                        hourlyResult.inserted(),
                        hourlyResult.updated(),
                        hourlyResult.unchanged()
                );

                hourlyIngestionSucceeded = true;

            } catch (Exception exception) {

                log.error(
                        "1H market-data ingestion failed for {}.",
                        symbol,
                        exception
                );
            }

            /*
             * Step 2: Aggregate completed 1H candles into 4H.
             *
             * If provider ingestion fails, do not attempt 4H
             * aggregation or forecast processing.
             */
            if (!hourlyIngestionSucceeded) {

                log.warn(
                        "Skipping 4H aggregation for {} because 1H ingestion failed.",
                        symbol
                );

                continue;
            }

            try {
                AggregationResult fourHourResult =
                        aggregationService.aggregateWithResult(
                                symbol,
                                "4H",
                                from,
                                to
                        );

                log.info(
                        "4H aggregation: symbol={}, inserted={}, updated={}, unchanged={}, skipped={}, latestCompleted={}, latestChanged={}",
                        symbol,
                        fourHourResult.inserted(),
                        fourHourResult.updated(),
                        fourHourResult.unchanged(),
                        fourHourResult.skipped(),
                        fourHourResult.latestCompletedBucketTime(),
                        fourHourResult.latestChangedBucketTime()
                );

                /*
                 * Do not require the latest completed 4H bucket
                 * to have changed during this aggregation cycle.
                 *
                 * ForecastingService checks the latest valid
                 * completed 4H candle and prevents duplicates.
                 */
                forecastingService.generateForecast(
                        symbol,
                        "4H"
                );

                log.info(
                        "4H forecast processing completed for {}.",
                        symbol
                );

            } catch (Exception exception) {

                log.error(
                        "4H aggregation or forecast processing failed for {}.",
                        symbol,
                        exception
                );
            }
        }

        log.info(
                "Automatic 1H collection and 4H aggregation cycle completed."
        );
    }
}
