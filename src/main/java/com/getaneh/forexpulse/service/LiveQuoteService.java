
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

    // Update live quotes for all active instruments
    public int updateAllActiveQuotes() {

        DataSource dataSource = dataSourceRepository
                .findByProviderKey(PROVIDER_KEY)
                .orElseThrow(() -> new IllegalStateException(
                        "SiftingIO data source is not registered."));

        List<Instrument> instruments =
                instrumentRepository.findByActiveTrue();

        int updatedCount = 0;

        log.info("Starting live quote updates for {} instruments.",
                instruments.size());

        for (Instrument instrument : instruments) {
            try {
                updateQuote(instrument, dataSource);
                updatedCount++;
            } catch (Exception exception) {
                log.error(
                        "Live quote update failed for {}",
                        instrument.getSymbol(),
                        exception
                );
            }
        }

        log.info(
                "Live quote updates completed. Successfully updated: {} of {}",
                updatedCount,
                instruments.size()
        );

        return updatedCount;
    }

    // Retrieve and save the latest quote for one instrument
    private void updateQuote(
            Instrument instrument,
            DataSource dataSource) {

        SiftingIoQuoteResponse response =
                liveQuoteClient.getLatestQuote(
                        instrument.getSymbol(),
                        instrument.getAssetClass()
                );

        OffsetDateTime quoteTime =
                Instant.ofEpochMilli(response.timestamp())
                        .atOffset(ZoneOffset.UTC);

        LiveQuote liveQuote = liveQuoteRepository
                .findByInstrumentAndDataSource(
                        instrument,
                        dataSource
                )
                .orElseGet(LiveQuote::new);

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
                "Live quote saved for {}. Bid: {}, Ask: {}",
                instrument.getSymbol(),
                response.bid(),
                response.ask()
        );
    }

    // Retrieve all saved live quotes for the REST API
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
