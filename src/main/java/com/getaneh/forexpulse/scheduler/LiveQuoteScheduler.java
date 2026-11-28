
package com.getaneh.forexpulse.scheduler;

import com.getaneh.forexpulse.service.LiveQuoteService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class LiveQuoteScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(LiveQuoteScheduler.class);

    private final LiveQuoteService liveQuoteService;

    public LiveQuoteScheduler(
            LiveQuoteService liveQuoteService) {

        this.liveQuoteService = liveQuoteService;
    }

    @Scheduled(
        fixedDelayString = "${app.live-quotes.interval-ms:60000}"
    )
    public void updateLiveQuotes() {

        log.info("Starting scheduled live quote update.");

        try {
            liveQuoteService.updateAllActiveQuotes();

        } catch (Exception exception) {

            log.error(
                    "Scheduled live quote update failed.",
                    exception
            );
        }
    }
}
