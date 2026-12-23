
package com.getaneh.forexpulse.marketdata;

import com.getaneh.forexpulse.entity.DataSource;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.repository.DataSourceRepository;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;
import com.getaneh.forexpulse.service.MarketPriceIngestionService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class MarketPriceIngestionServiceTest {

    private SiftingIoMarketDataClient marketDataClient;
    private InstrumentRepository instrumentRepository;
    private DataSourceRepository dataSourceRepository;
    private MarketPriceRepository marketPriceRepository;
    private MarketSessionService marketSessionService;

    private MarketPriceIngestionService ingestionService;

    private Instrument instrument;
    private DataSource dataSource;

    @BeforeEach
    void setUp() {

        marketDataClient = mock(SiftingIoMarketDataClient.class);
        instrumentRepository = mock(InstrumentRepository.class);
        dataSourceRepository = mock(DataSourceRepository.class);
        marketPriceRepository = mock(MarketPriceRepository.class);
        marketSessionService = mock(MarketSessionService.class);

        ingestionService = new MarketPriceIngestionService(
                marketDataClient,
                instrumentRepository,
                dataSourceRepository,
                marketPriceRepository,
                marketSessionService
        );

        instrument = new Instrument();
        instrument.setSymbol("XAU/USD");
        instrument.setAssetClass("METAL");
        instrument.setActive(true);

        dataSource = new DataSource();
        dataSource.setProviderKey("siftingio");

        when(instrumentRepository.findBySymbolIgnoreCase("XAU/USD"))
                .thenReturn(Optional.of(instrument));

        when(dataSourceRepository.findByProviderKey("siftingio"))
                .thenReturn(Optional.of(dataSource));

        when(marketPriceRepository
                .findByInstrumentAndDataSourceAndTimeframeAndCandleTime(
                        any(Instrument.class),
                        any(DataSource.class),
                        anyString(),
                        any()))
                .thenReturn(Optional.empty());

        when(marketPriceRepository.save(any(MarketPrice.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        when(marketSessionService.isMarketOpenAt(any(Instant.class)))
                .thenReturn(false);
    }

    @Test
    void shouldAcceptTechnicallyValidHistoricalTimestampWithoutArbitraryMinimumYear() {

        Instant historicalTime =
                Instant.parse("1800-01-04T12:00:00Z");

        SiftingIoCandle candle = validCandle(historicalTime);

        mockProviderResponse("1800-01-04", "1800-01-04", candle);

        assertDoesNotThrow(() ->
                ingestionService.importHistoricalCandlesWithResult(
                        "XAU/USD",
                        "1800-01-04",
                        "1800-01-04",
                        "15M"
                )
        );

        verify(marketPriceRepository, times(1))
                .save(any(MarketPrice.class));
    }

    @Test
    void shouldNotSaveFutureCandle() {

        Instant futureTime =
                Instant.parse("2200-01-04T12:00:00Z");

        SiftingIoCandle candle = validCandle(futureTime);

        mockProviderResponse("2200-01-04", "2200-01-04", candle);

        ingestionService.importHistoricalCandlesWithResult(
                "XAU/USD",
                "2200-01-04",
                "2200-01-04",
                "15M"
        );

        verify(marketPriceRepository, never())
                .save(any(MarketPrice.class));
    }

    @Test
    void shouldRejectEmptyProviderResponse() {

        when(marketDataClient.getHistoricalBars(
                anyString(),
                any(),
                anyString(),
                anyString(),
                anyString()
        )).thenReturn(new SiftingIoBarsResponse(List.of(), null));

        assertThrows(
                IllegalStateException.class,
                () -> ingestionService.importHistoricalCandlesWithResult(
                        "XAU/USD",
                        "1800-01-04",
                        "1800-01-04",
                        "15M"
                )
        );

        verifyNoInteractions(marketPriceRepository);
    }

    @Test
    void shouldRejectMisalignedFifteenMinuteTimestamp() {

        Instant misalignedTime =
                Instant.parse("1800-01-04T12:07:00Z");

        SiftingIoCandle candle = validCandle(misalignedTime);

        mockProviderResponse("1800-01-04", "1800-01-04", candle);

        assertThrows(
                IllegalStateException.class,
                () -> ingestionService.importHistoricalCandlesWithResult(
                        "XAU/USD",
                        "1800-01-04",
                        "1800-01-04",
                        "15M"
                )
        );

        verifyNoInteractions(marketPriceRepository);
    }

    @Test
    void shouldRejectMisalignedOneHourTimestamp() {

        Instant misalignedTime =
                Instant.parse("1800-01-04T12:15:00Z");

        SiftingIoCandle candle = validCandle(misalignedTime);

        mockProviderResponse("1800-01-04", "1800-01-04", candle);

        assertThrows(
                IllegalStateException.class,
                () -> ingestionService.importHistoricalCandlesWithResult(
                        "XAU/USD",
                        "1800-01-04",
                        "1800-01-04",
                        "1H"
                )
        );

        verifyNoInteractions(marketPriceRepository);
    }

    @Test
    void shouldRejectIncompleteResponseWithoutSavingPartialCandles() {

        Instant firstCandleTime =
                Instant.parse("2026-12-22T00:00:00Z");

        SiftingIoCandle candle = validCandle(firstCandleTime);

        when(marketSessionService.isMarketOpenAt(any(Instant.class)))
                .thenReturn(true);

        mockProviderResponse("2026-12-22", "2026-12-22", candle);

        assertThrows(
                IllegalStateException.class,
                () -> ingestionService.importHistoricalCandlesWithResult(
                        "XAU/USD",
                        "2026-12-22",
                        "2026-12-22",
                        "15M"
                )
        );

        verifyNoInteractions(marketPriceRepository);
    }

    @Test
    void shouldAcceptIdenticalDuplicatesOnlyOnceAndPreserveVolume() {

        Instant candleTime =
                Instant.parse("1800-01-04T12:00:00Z");

        SiftingIoCandle first = validCandle(candleTime);
        SiftingIoCandle duplicate = validCandle(candleTime);

        mockProviderResponse(
                "1800-01-04",
                "1800-01-04",
                first,
                duplicate
        );

        ingestionService.importHistoricalCandlesWithResult(
                "XAU/USD",
                "1800-01-04",
                "1800-01-04",
                "15M"
        );

        verify(marketPriceRepository, times(1))
                .save(any(MarketPrice.class));

        org.mockito.ArgumentCaptor<MarketPrice> captor =
                org.mockito.ArgumentCaptor.forClass(MarketPrice.class);

        verify(marketPriceRepository).save(captor.capture());

        MarketPrice saved = captor.getValue();

        org.junit.jupiter.api.Assertions.assertEquals(
                123.45,
                saved.getVolume().doubleValue(),
                0.000001
        );
    }

    @Test
    void shouldRejectConflictingDuplicatesBeforeSavingAnything() {

        Instant candleTime =
                Instant.parse("1800-01-04T12:00:00Z");

        SiftingIoCandle first = validCandle(candleTime);

        SiftingIoCandle conflicting = new SiftingIoCandle(
                candleTime.toEpochMilli(),
                new BigDecimal("2650.00"),
                new BigDecimal("2660.00"),
                new BigDecimal("2640.00"),
                new BigDecimal("2656.00"),
                new BigDecimal("123.45")
        );

        mockProviderResponse(
                "1800-01-04",
                "1800-01-04",
                first,
                conflicting
        );

        assertThrows(
                IllegalStateException.class,
                () -> ingestionService.importHistoricalCandlesWithResult(
                        "XAU/USD",
                        "1800-01-04",
                        "1800-01-04",
                        "15M"
                )
        );

        verifyNoInteractions(marketPriceRepository);
    }

    private SiftingIoCandle validCandle(Instant timestamp) {

        return new SiftingIoCandle(
                timestamp.toEpochMilli(),
                new BigDecimal("2650.00"),
                new BigDecimal("2660.00"),
                new BigDecimal("2640.00"),
                new BigDecimal("2655.00"),
                new BigDecimal("123.45")
        );
    }

    private void mockProviderResponse(
            String start,
            String end,
            SiftingIoCandle... candles) {

        String providerEnd = LocalDate.parse(end)
                .plusDays(1)
                .atStartOfDay()
                .atOffset(ZoneOffset.UTC)
                .minusSeconds(1)
                .toString();

        when(marketDataClient.getHistoricalBars(
                eq("XAUUSD"),
                eq("METAL"),
                eq(start),
                eq(providerEnd),
                eq("15m")
        )).thenReturn(
                new SiftingIoBarsResponse(
                        List.of(candles),
                        null
                )
        );

        when(marketDataClient.getHistoricalBars(
                eq("XAUUSD"),
                eq("METAL"),
                eq(start),
                eq(providerEnd),
                eq("1h")
        )).thenReturn(
                new SiftingIoBarsResponse(
                        List.of(candles),
                        null
                )
        );
    }
}
