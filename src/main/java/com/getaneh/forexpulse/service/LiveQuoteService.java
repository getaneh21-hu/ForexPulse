
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.dto.LiveQuoteResponse;
import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.LiveQuote;
import com.getaneh.forexpulse.marketdata.SiftingIoLiveQuoteClient;
import com.getaneh.forexpulse.marketdata.SiftingIoQuoteResponse;
import com.getaneh.forexpulse.repository.DataSourceRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.LiveQuoteRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class LiveQuoteService {

    private static final Logger log =
            LoggerFactory.getLogger(LiveQuoteService.class);

    private static final String PROVIDER_KEY = "siftingio";

    private static final long MAX_QUOTE_AGE_SECONDS = 300;
    private static final long FUTURE_TIMESTAMP_TOLERANCE_SECONDS = 30;

    private final SiftingIoLiveQuoteClient liveQuoteClient;
    private final InstrumentRepository instrumentRepository;
    private final DataSourceRepository dataSourceRepository;
    private final LiveQuoteRepository liveQuoteRepository;

    public LiveQuoteService(
            SiftingIoLiveQuoteClient liveQuoteClient,
            InstrumentRepository instrumentRepository,
            DataSourceRepository dataSourceRepository,
            LiveQuoteRepository liveQuoteRepository) {

        this.liveQuoteClient = liveQuoteClient;
        this.instrumentRepository = instrumentRepository;
        this.dataSourceRepository = dataSourceRepository;
        this.liveQuoteRepository = liveQuoteRepository;
    }

    public int updateAllActiveQuotes() {

        DataSource dataSource = dataSourceRepository
                .findByProviderKey(PROVIDER_KEY)
                .orElseThrow(() -> new IllegalStateException(
                        "SiftingIO data source is not registered."));

        List<Instrument> instruments =
                instrumentRepository.findByActiveTrue();

        int updatedCount = 0;

        log.info(
                "Starting live quote updates for {} instruments.",
                instruments.size()
        );

        for (Instrument instrument : instruments) {
            try {
                if (updateQuote(instrument, dataSource)) {
                    updatedCount++;
                }
            } catch (Exception exception) {
                log.error(
                        "Live quote update failed for {}. "
                                + "Existing valid quote is preserved.",
                        instrument.getSymbol(),
                        exception
                );
            }
        }

        log.info(
                "Live quote updates completed. Fresh quotes saved: {} of {}",
                updatedCount,
                instruments.size()
        );

        return updatedCount;
    }

    private boolean updateQuote(
            Instrument instrument,
            DataSource dataSource) {

        SiftingIoQuoteResponse response =
                liveQuoteClient.getLatestQuote(
                        instrument.getSymbol(),
                        instrument.getAssetClass()
                );

        Instant now = Instant.now();

        Instant providerInstant =
                Instant.ofEpochMilli(response.timestamp());

        OffsetDateTime quoteTime =
                providerInstant.atOffset(ZoneOffset.UTC);

        // Reject timestamps too far in the future.
        if (providerInstant.isAfter(
                now.plusSeconds(FUTURE_TIMESTAMP_TOLERANCE_SECONDS))) {

            log.warn(
                    "Rejected future-dated quote for {}. Provider time: {}",
                    instrument.getSymbol(),
                    quoteTime
            );

            return false;
        }

        // Reject quotes older than five minutes.
        if (providerInstant.isBefore(
                now.minusSeconds(MAX_QUOTE_AGE_SECONDS))) {

            log.warn(
                    "Rejected stale quote for {}. Provider time: {}",
                    instrument.getSymbol(),
                    quoteTime
            );

            return false;
        }

        LiveQuote liveQuote = liveQuoteRepository
                .findByInstrumentAndDataSource(
                        instrument,
                        dataSource
                )
                .orElse(null);

        if (liveQuote != null) {

            OffsetDateTime previousQuoteTime =
                    liveQuote.getQuoteTime();

            // Ignore duplicate timestamps.
            if (quoteTime.isEqual(previousQuoteTime)) {

                log.debug(
                        "Ignoring duplicate quote for {}. Timestamp: {}",
                        instrument.getSymbol(),
                        quoteTime
                );

                return false;
            }

            // Never allow an older quote to overwrite a newer quote.
            if (quoteTime.isBefore(previousQuoteTime)) {

                log.warn(
                        "Rejected out-of-order quote for {}. "
                                + "Incoming: {}, stored: {}",
                        instrument.getSymbol(),
                        quoteTime,
                        previousQuoteTime
                );

                return false;
            }

        } else {
            liveQuote = new LiveQuote();
        }

        liveQuote.setInstrument(instrument);
        liveQuote.setDataSource(dataSource);
        liveQuote.setBid(response.bid());
        liveQuote.setAsk(response.ask());
        liveQuote.setBidSize(response.bidSize());
        liveQuote.setAskSize(response.askSize());
        liveQuote.setQuoteTime(quoteTime);
        liveQuote.setRetrievedAt(
                OffsetDateTime.now(ZoneOffset.UTC)
        );

        liveQuoteRepository.save(liveQuote);

        log.info(
                "Fresh live quote saved for {}. Bid: {}, Ask: {}, "
                        + "Provider time: {}",
                instrument.getSymbol(),
                response.bid(),
                response.ask(),
                quoteTime
        );

        return true;
    }

    @Transactional(readOnly = true)
    public List<LiveQuoteResponse> getAllLiveQuotes() {

        return liveQuoteRepository
                .findAllByOrderByQuoteTimeDesc()
                .stream()
                .map(quote -> new LiveQuoteResponse(
                        quote.getInstrument().getSymbol(),
                        quote.getBid(),
                        quote.getAsk(),
                        quote.getAsk().subtract(quote.getBid()),
                        quote.getBidSize(),
                        quote.getAskSize(),
                        quote.getQuoteTime(),
                        quote.getRetrievedAt()
                ))
                .toList();
    }
}
