
package com.getaneh.forexpulse.scheduler;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.forecasting.ForecastingService;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.service.MarketPriceIngestionService;
import com.getaneh.forexpulse.service.TimeframeAggregationService;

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

    // Update 15M candles and generate a 15M forecast every 15 minutes.
    @Scheduled(
            fixedDelayString = "${app.market-data.interval-ms:900000}"
    )
    public void updateMarketPrices() {

        LocalDate endDate = LocalDate.now(ZoneOffset.UTC);
        LocalDate startDate = endDate.minusDays(2);

        log.info("Starting automatic 15M market-price and forecast updates.");

        for (Instrument instrument :
                instrumentRepository.findByActiveTrue()) {

            String symbol = instrument.getSymbol();

            if (!TARGET_SYMBOL.equalsIgnoreCase(symbol)) {
                continue;
            }

            try {
                int imported = ingestionService.importHistoricalCandles(
                        symbol,
                        startDate.toString(),
                        endDate.toString(),
                        "15M"
                );

                log.info(
                        "15M update completed for {}. New candles: {}",
                        symbol,
                        imported
                );

                forecastingService.generateForecast(
                        symbol,
                        "15M"
                );

                log.info(
                        "Automatic 15M forecast generated or already exists for {}.",
                        symbol
                );

            } catch (Exception exception) {

                log.error(
                        "15M market-data update or forecast generation failed for {}",
                        symbol,
                        exception
                );
            }
        }

        log.info("Automatic 15M market-price and forecast update completed.");
    }

    // Update 1H candles, aggregate 4H and 1D,
    // then generate forecasts every hour.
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

        log.info("Starting automatic 1H, 4H, 1D market-data and forecast updates.");

        for (Instrument instrument :
                instrumentRepository.findByActiveTrue()) {

            String symbol = instrument.getSymbol();

            if (!TARGET_SYMBOL.equalsIgnoreCase(symbol)) {
                continue;
            }

            try {
                int importedHourly =
                        ingestionService.importHistoricalCandles(
                                symbol,
                                startDate.toString(),
                                endDate.toString(),
                                "1H"
                        );

                log.info(
                        "1H update completed for {}. New candles: {}",
                        symbol,
                        importedHourly
                );

                // Generate 1H only after successful hourly ingestion.
                forecastingService.generateForecast(
                        symbol,
                        "1H"
                );

                log.info(
                        "Automatic 1H forecast generated or already exists for {}.",
                        symbol
                );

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

                // Generate 4H only after successful aggregation.
                forecastingService.generateForecast(
                        symbol,
                        "4H"
                );

                log.info(
                        "Automatic 4H forecast generated or already exists for {}.",
                        symbol
                );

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

                // Generate 1D only after successful aggregation.
                forecastingService.generateForecast(
                        symbol,
                        "1D"
                );

                log.info(
                        "Automatic 1D forecast generated or already exists for {}.",
                        symbol
                );

            } catch (Exception exception) {

                log.error(
                        "Hourly market-data update or forecast generation failed for {}",
                        symbol,
                        exception
                );
            }
        }

        log.info("Automatic hourly market-data and forecast update completed.");
    }
}
