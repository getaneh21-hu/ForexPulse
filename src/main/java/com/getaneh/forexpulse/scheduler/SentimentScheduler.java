
package com.getaneh.forexpulse.scheduler;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.repository.DataSourceRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.SentimentRepository;
import com.getaneh.forexpulse.sentiment.MockSentimentProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(
        name = "app.sentiment.enabled",
        havingValue = "true",
        matchIfMissing = false
)
public class SentimentScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(SentimentScheduler.class);

    private final DataSourceRepository dataSourceRepository;
    private final InstrumentRepository instrumentRepository;
    private final SentimentRepository sentimentRepository;
    private final MockSentimentProvider mockSentimentProvider;

    @Value("${app.sentiment.provider:mock}")
    private String providerKey;

    public SentimentScheduler(
            DataSourceRepository dataSourceRepository,
            InstrumentRepository instrumentRepository,
            SentimentRepository sentimentRepository,
            MockSentimentProvider mockSentimentProvider) {
        this.dataSourceRepository = dataSourceRepository;
        this.instrumentRepository = instrumentRepository;
        this.sentimentRepository = sentimentRepository;
        this.mockSentimentProvider = mockSentimentProvider;
    }

    @Scheduled(fixedDelayString =
            "${app.sentiment.interval-ms:60000}")
    @Transactional
    public void updateSentimentData() {

        DataSource dataSource = dataSourceRepository
                .findByProviderKey(providerKey)
                .filter(source -> Boolean.TRUE.equals(source.getEnabled()))
                .orElse(null);

        if (dataSource == null) {
            log.warn("Sentiment data source '{}' is missing or disabled.",
                    providerKey);
            return;
        }

        for (Instrument instrument :
                instrumentRepository.findByActiveTrue()) {

            try {
                var sentiment = mockSentimentProvider.generate(
                        instrument, dataSource);

                sentimentRepository.save(sentiment);

                log.info("Updated sentiment for {}",
                        instrument.getSymbol());

            } catch (Exception exception) {
                log.error("Failed to update sentiment for {}",
                        instrument.getSymbol(), exception);
            }
        }
    }
}
