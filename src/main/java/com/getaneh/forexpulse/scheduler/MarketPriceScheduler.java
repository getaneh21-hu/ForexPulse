
package com.getaneh.forexpulse.scheduler;

import com.getaneh.forexpulse.entity.Instrument;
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

    private final InstrumentRepository instrumentRepository;
    private final MarketPriceIngestionService ingestionService;
    private final TimeframeAggregationService aggregationService;

    public MarketPriceScheduler(
            InstrumentRepository instrumentRepository,
            MarketPriceIngestionService ingestionService,
            TimeframeAggregationService aggregationService) {

        this.instrumentRepository = instrumentRepository;
        this.ingestionService = ingestionService;
        this.aggregationService = aggregationService;
    }

    // Update 15M candles every 15 minutes.
    @Scheduled(
            fixedDelayString = "${app.market-data.interval-ms:900000}"
    )
    public void updateMarketPrices() {

        LocalDate endDate = LocalDate.now(ZoneOffset.UTC);
        LocalDate startDate = endDate.minusDays(2);

        log.info("Starting automatic 15M market-price updates.");

        for (Instrument instrument :
                instrumentRepository.findByActiveTrue()) {

            try {
                int imported = ingestionService.importHistoricalCandles(
                        instrument.getSymbol(),
                        startDate.toString(),
                        endDate.toString(),
                        "15M"
                );

                log.info(
                        "15M update completed for {}. New candles: {}",
                        instrument.getSymbol(),
                        imported
                );

            } catch (Exception exception) {

                log.error(
                        "15M update failed for {}",
                        instrument.getSymbol(),
                        exception
                );
            }
        }

        log.info("Automatic 15M market-price update completed.");
    }

    // Update 1H candles once per hour.
    // Fetch two days of hourly history to recover recent gaps
    // and provide enough history for New York daily sessions.
    @Scheduled(
            fixedDelayString = "${app.market-data.hourly-interval-ms:3600000}",
            initialDelayString = "${app.market-data.hourly-initial-delay-ms:60000}"
    )
    public void updateHourlyMarketPrices() {

        LocalDate endDate = LocalDate.now(ZoneOffset.UTC);

        // Fetch an additional day of history.
        LocalDate startDate = endDate.minusDays(2);

        OffsetDateTime from =
                startDate.atStartOfDay()
                        .atOffset(ZoneOffset.UTC);

        OffsetDateTime to =
                endDate.plusDays(1)
                        .atStartOfDay()
                        .atOffset(ZoneOffset.UTC)
                        .minusNanos(1);

        log.info("Starting automatic 1H, 4H and 1D updates.");

        for (Instrument instrument :
                instrumentRepository.findByActiveTrue()) {

            String symbol = instrument.getSymbol();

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

                int importedFourHour =
                        aggregationService.aggregate(
                                symbol,
                                "4H",
                                from,
                                to
                        );

                int importedDaily =
                        aggregationService.aggregate(
                                symbol,
                                "1D",
                                from,
                                to
                        );

                log.info(
                        "Aggregation completed for {}. New 4H candles: {}, new 1D candles: {}",
                        symbol,
                        importedFourHour,
                        importedDaily
                );

            } catch (Exception exception) {

                log.error(
                        "Hourly update or aggregation failed for {}",
                        symbol,
                        exception
                );
            }
        }

        log.info("Automatic 1H, 4H and 1D updates completed.");
    }
}
