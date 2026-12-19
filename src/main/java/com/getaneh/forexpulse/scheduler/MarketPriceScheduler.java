
package com.getaneh.forexpulse.scheduler;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.forecasting.ForecastingService;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.service.MarketDataIngestionResult;
import com.getaneh.forexpulse.service.MarketPriceIngestionService;
import com.getaneh.forexpulse.service.TimeframeAggregationService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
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
     * Import 15M candles and generate a forecast only when
     * the latest completed candle has actually changed.
     */
    @Scheduled(
            fixedDelayString = "${app.market-data.interval-ms:900000}"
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
                        "15M ingestion: symbol={}, returned={}, inserted={}, updated={}, unchanged={}",
                        symbol,
                        result.providerReturned(),
                        result.inserted(),
                        result.updated(),
                        result.unchanged()
                );

                if (!hasFreshCompletedChange(
                        result,
                        Duration.ofMinutes(15))) {

                    log.info(
                            "Waiting for fresh completed 15M XAU/USD candle. No forecast generated."
                    );
                    continue;
                }

                forecastingService.generateForecast(symbol, "15M");

                log.info(
                        "15M forecast processing triggered for {}.",
                        symbol
                );

            } catch (Exception exception) {

                log.error(
                        "15M market-data update failed for {}. Waiting for the next scheduled attempt.",
                        symbol,
                        exception
                );
            }
        }

        log.info("Automatic 15M update cycle completed.");
    }

    /**
     * Import 1H candles, then build completed 4H and 1D candles.
     * Each forecast is generated only when its own timeframe
     * receives a new completed candle.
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

        log.info("Starting automatic XAU/USD hourly data update.");

        for (Instrument instrument :
                instrumentRepository.findByActiveTrue()) {

            String symbol = instrument.getSymbol();

            if (!TARGET_SYMBOL.equalsIgnoreCase(symbol)) {
                continue;
            }

            try {
                // 1H: import real provider data.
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

                if (hasFreshCompletedChange(
                        hourlyResult,
                        Duration.ofHours(1))) {

                    forecastingService.generateForecast(
                            symbol,
                            "1H"
                    );

                    log.info("1H forecast processing triggered for {}.", symbol);

                } else {

                    log.info(
                            "No fresh completed 1H candle for {}. Skipping 1H forecast.",
                            symbol
                    );
                }

                // 4H: aggregate completed hourly candles.
                int importedFourHour =
                        aggregationService.aggregate(
                                symbol,
                                "4H",
                                from,
                                to
                        );

                log.info(
                        "4H aggregation completed for {}. New candles: {}",
                        symbol,
                        importedFourHour
                );

                if (importedFourHour > 0) {

                    forecastingService.generateForecast(
                            symbol,
                            "4H"
                    );

                    log.info("4H forecast processing triggered for {}.", symbol);

                } else {

                    log.info(
                            "No new completed 4H candle for {}. Skipping 4H forecast.",
                            symbol
                    );
                }

                // 1D: aggregate completed hourly candles.
                int importedDaily =
                        aggregationService.aggregate(
                                symbol,
                                "1D",
                                from,
                                to
                        );

                log.info(
                        "1D aggregation completed for {}. New candles: {}",
                        symbol,
                        importedDaily
                );

                if (importedDaily > 0) {

                    forecastingService.generateForecast(
                            symbol,
                            "1D"
                    );

                    log.info("1D forecast processing triggered for {}.", symbol);

                } else {

                    log.info(
                            "No new completed 1D candle for {}. Skipping 1D forecast.",
                            symbol
                    );
                }

            } catch (Exception exception) {

                log.error(
                        "Hourly market-data update failed for {}. Waiting for the next scheduled attempt.",
                        symbol,
                        exception
                );
            }
        }

        log.info("Automatic hourly update cycle completed.");
    }

    /**
     * A forecast can be triggered only when:
     * 1. The ingestion service detected an actual OHLC change.
     * 2. The changed candle is the latest returned candle.
     * 3. The candle's timeframe has fully elapsed.
     */
    private boolean hasFreshCompletedChange(
            MarketDataIngestionResult result,
            Duration timeframeDuration) {

        if (result == null || !result.hasChanges()) {
            return false;
        }

        OffsetDateTime latestCandle =
                result.latestCandleTime();

        OffsetDateTime latestChangedCandle =
                result.latestChangedCandleTime();

        if (latestCandle == null || latestChangedCandle == null) {
            return false;
        }

        if (!latestCandle.isEqual(latestChangedCandle)) {
            return false;
        }

        OffsetDateTime candleCompletionTime =
                latestCandle.plus(timeframeDuration);

        return !candleCompletionTime.isAfter(
                OffsetDateTime.now(ZoneOffset.UTC)
        );
    }
}
