
package com.getaneh.forexpulse.marketdata;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class SiftingIoLiveQuoteClientTest {

    private SiftingIoLiveQuoteClient client;

    private Instant fixedNow;

    @BeforeEach
    void setUp() {
        client = new SiftingIoLiveQuoteClient(
                "https://example.com",
                "test-api-key"
        );

        fixedNow = Instant.parse("2026-12-22T00:00:00Z");
    }

    @Test
    void shouldRejectQuoteOlderThan120Seconds() {

        SiftingIoQuoteResponse quote = validQuote(
                fixedNow.minusSeconds(121).toEpochMilli()
        );

        assertThrows(
                IllegalStateException.class,
                () -> client.validateQuote(quote, "XAUUSD", fixedNow)
        );
    }

    @Test
    void shouldAcceptQuoteWithin120Seconds() {

        SiftingIoQuoteResponse quote = validQuote(
                fixedNow.minusSeconds(119).toEpochMilli()
        );

        assertDoesNotThrow(
                () -> client.validateQuote(quote, "XAUUSD", fixedNow)
        );
    }

    @Test
    void shouldAcceptQuoteExactly120SecondsOld() {

        SiftingIoQuoteResponse quote = validQuote(
                fixedNow.minusSeconds(120).toEpochMilli()
        );

        assertDoesNotThrow(
                () -> client.validateQuote(quote, "XAUUSD", fixedNow)
        );
    }

    @Test
    void shouldRejectQuoteMoreThanFiveSecondsInFuture() {

        SiftingIoQuoteResponse quote = validQuote(
                fixedNow.plusSeconds(6).toEpochMilli()
        );

        assertThrows(
                IllegalStateException.class,
                () -> client.validateQuote(quote, "XAUUSD", fixedNow)
        );
    }

    @Test
    void shouldAcceptQuoteWithinFiveSecondFutureTolerance() {

        SiftingIoQuoteResponse quote = validQuote(
                fixedNow.plusSeconds(4).toEpochMilli()
        );

        assertDoesNotThrow(
                () -> client.validateQuote(quote, "XAUUSD", fixedNow)
        );
    }

    @Test
    void shouldAcceptQuoteExactlyFiveSecondsInFuture() {

        SiftingIoQuoteResponse quote = validQuote(
                fixedNow.plusSeconds(5).toEpochMilli()
        );

        assertDoesNotThrow(
                () -> client.validateQuote(quote, "XAUUSD", fixedNow)
        );
    }

    private SiftingIoQuoteResponse validQuote(long timestamp) {

        return new SiftingIoQuoteResponse(
                "XAUUSD",
                new BigDecimal("4300.00"),
                BigDecimal.ONE,
                new BigDecimal("4300.50"),
                BigDecimal.ONE,
                timestamp
        );
    }
}
