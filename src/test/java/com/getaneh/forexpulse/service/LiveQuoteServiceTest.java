
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.LiveQuote;
import com.getaneh.forexpulse.marketdata.SiftingIoLiveQuoteClient;
import com.getaneh.forexpulse.marketdata.SiftingIoQuoteResponse;
import com.getaneh.forexpulse.repository.DataSourceRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.LiveQuoteRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LiveQuoteServiceTest {

    private SiftingIoLiveQuoteClient liveQuoteClient;
    private InstrumentRepository instrumentRepository;
    private DataSourceRepository dataSourceRepository;
    private LiveQuoteRepository liveQuoteRepository;

    private LiveQuoteService service;

    private Instrument instrument;
    private DataSource dataSource;

    @BeforeEach
    void setUp() {

        liveQuoteClient = mock(SiftingIoLiveQuoteClient.class);
        instrumentRepository = mock(InstrumentRepository.class);
        dataSourceRepository = mock(DataSourceRepository.class);
        liveQuoteRepository = mock(LiveQuoteRepository.class);

        service = new LiveQuoteService(
                liveQuoteClient,
                instrumentRepository,
                dataSourceRepository,
                liveQuoteRepository
        );

        instrument = mock(Instrument.class);
        dataSource = mock(DataSource.class);

        when(instrument.getSymbol()).thenReturn("XAU/USD");
        when(instrument.getAssetClass()).thenReturn("METAL");

        when(dataSourceRepository.findByProviderKey("siftingio"))
                .thenReturn(Optional.of(dataSource));

        when(instrumentRepository.findByActiveTrue())
                .thenReturn(List.of(instrument));

        when(liveQuoteRepository.findByInstrumentAndDataSource(
                instrument, dataSource))
                .thenReturn(Optional.empty());
    }

    @Test
    void shouldSaveFreshQuote() {

        long timestamp = Instant.now().toEpochMilli();

        mockProviderQuote(timestamp);

        int updated = service.updateAllActiveQuotes();

        assertEquals(1, updated);
        verify(liveQuoteRepository).save(any(LiveQuote.class));
    }

    @Test
    void shouldRejectQuoteOlderThanFiveMinutes() {

        long timestamp = Instant.now()
                .minusSeconds(301)
                .toEpochMilli();

        mockProviderQuote(timestamp);

        int updated = service.updateAllActiveQuotes();

        assertEquals(0, updated);
        verify(liveQuoteRepository, never()).save(any());
    }

    @Test
    void shouldRejectFutureDatedQuote() {

        long timestamp = Instant.now()
                .plusSeconds(60)
                .toEpochMilli();

        mockProviderQuote(timestamp);

        int updated = service.updateAllActiveQuotes();

        assertEquals(0, updated);
        verify(liveQuoteRepository, never()).save(any());
    }

    @Test
    void shouldIgnoreDuplicateTimestamp() {

        long timestamp = Instant.now().toEpochMilli();

        LiveQuote existing = existingQuote(timestamp);

        when(liveQuoteRepository.findByInstrumentAndDataSource(
                instrument, dataSource))
                .thenReturn(Optional.of(existing));

        mockProviderQuote(timestamp);

        int updated = service.updateAllActiveQuotes();

        assertEquals(0, updated);
        verify(liveQuoteRepository, never()).save(any());
    }

    @Test
    void shouldRejectOlderQuote() {

        long previousTimestamp = Instant.now()
                .minusSeconds(10)
                .toEpochMilli();

        long incomingTimestamp = Instant.now()
                .minusSeconds(20)
                .toEpochMilli();

        LiveQuote existing = existingQuote(previousTimestamp);

        when(liveQuoteRepository.findByInstrumentAndDataSource(
                instrument, dataSource))
                .thenReturn(Optional.of(existing));

        mockProviderQuote(incomingTimestamp);

        int updated = service.updateAllActiveQuotes();

        assertEquals(0, updated);
        verify(liveQuoteRepository, never()).save(any());
    }

    @Test
    void shouldPreserveExistingQuoteWhenProviderFails() {

        LiveQuote existing = existingQuote(
                Instant.now().minusSeconds(10).toEpochMilli()
        );

        when(liveQuoteRepository.findByInstrumentAndDataSource(
                instrument, dataSource))
                .thenReturn(Optional.of(existing));

        when(liveQuoteClient.getLatestQuote("XAU/USD", "METAL"))
                .thenThrow(new IllegalStateException("Provider unavailable"));

        int updated = service.updateAllActiveQuotes();

        assertEquals(0, updated);
        verify(liveQuoteRepository, never()).save(any());

        assertNotNull(existing.getQuoteTime());
    }

    private void mockProviderQuote(long timestamp) {

        SiftingIoQuoteResponse response =
                new SiftingIoQuoteResponse(
                        "XAUUSD",
                        new BigDecimal("4300.00"),
                        BigDecimal.ONE,
                        new BigDecimal("4300.50"),
                        BigDecimal.ONE,
                        timestamp
                );

        when(liveQuoteClient.getLatestQuote("XAU/USD", "METAL"))
                .thenReturn(response);
    }

    private LiveQuote existingQuote(long timestamp) {

        LiveQuote quote = new LiveQuote();

        quote.setInstrument(instrument);
        quote.setDataSource(dataSource);
        quote.setBid(new BigDecimal("4299.00"));
        quote.setAsk(new BigDecimal("4299.50"));
        quote.setQuoteTime(
                Instant.ofEpochMilli(timestamp)
                        .atOffset(ZoneOffset.UTC)
        );
        quote.setRetrievedAt(OffsetDateTime.now(ZoneOffset.UTC));

        return quote;
    }
}
