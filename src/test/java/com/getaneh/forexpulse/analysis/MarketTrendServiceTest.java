
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MarketTrendServiceTest {

    private static final Instant FIFTEEN_MINUTE_CANDLE_OPEN =
            Instant.parse("2026-12-22T12:00:00Z");

    private static final Instant FOUR_HOUR_CANDLE_OPEN =
            Instant.parse("2026-12-22T08:00:00Z");

    private MarketTrendService service;

    @BeforeEach
    void setUp() {

        service = new MarketTrendService(
                null,
                null,
                null,
                Clock.fixed(
                        Instant.parse("2026-12-22T16:00:00Z"),
                        ZoneOffset.UTC
                )
        );
    }

    @Test
    void fifteenMinuteCandleShouldBeAcceptedAtFourMinutesFiftyNineSeconds() {

        assertFifteenMinuteAccepted(
                FIFTEEN_MINUTE_CANDLE_OPEN,
                15 * 60 + 4 * 60 + 59
        );
    }

    @Test
    void fifteenMinuteCandleShouldBeAcceptedAtExactlyFiveMinutes() {

        assertFifteenMinuteAccepted(
                FIFTEEN_MINUTE_CANDLE_OPEN,
                15 * 60 + 5 * 60
        );
    }

    @Test
    void fifteenMinuteCandleShouldBeRejectedAtFiveMinutesOneSecond() {

        assertFifteenMinuteRejected(
                FIFTEEN_MINUTE_CANDLE_OPEN,
                15 * 60 + 5 * 60 + 1
        );
    }

    @Test
    void fourHourCandleShouldBeAcceptedAtFiftyNineMinutesFiftyNineSeconds() {

        assertFourHourAccepted(
                FOUR_HOUR_CANDLE_OPEN,
                4 * 60 * 60 + 59 * 60 + 59
        );
    }

    @Test
    void fourHourCandleShouldBeAcceptedAtExactlyOneHour() {

        assertFourHourAccepted(
                FOUR_HOUR_CANDLE_OPEN,
                4 * 60 * 60 + 60 * 60
        );
    }

    @Test
    void fourHourCandleShouldBeRejectedAtOneHourOneSecond() {

        assertFourHourRejected(
                FOUR_HOUR_CANDLE_OPEN,
                4 * 60 * 60 + 60 * 60 + 1
        );
    }

    @Test
    void incompleteFifteenMinuteCandleShouldBeRejected() {

        Instant completionTime =
                FIFTEEN_MINUTE_CANDLE_OPEN.plusSeconds(15 * 60);

        Instant now = completionTime.minusSeconds(1);

        MarketPrice candle =
                candleAt(FIFTEEN_MINUTE_CANDLE_OPEN);

        assertThrows(
                IllegalStateException.class,
                () -> service.validateLatestCandleFreshness(
                        candle,
                        "15M",
                        now
                )
        );
    }

    @Test
    void incompleteFourHourCandleShouldBeRejected() {

        Instant completionTime =
                FOUR_HOUR_CANDLE_OPEN.plusSeconds(4 * 60 * 60);

        Instant now = completionTime.minusSeconds(1);

        MarketPrice candle =
                candleAt(FOUR_HOUR_CANDLE_OPEN);

        assertThrows(
                IllegalStateException.class,
                () -> service.validateLatestCandleFreshness(
                        candle,
                        "4H",
                        now
                )
        );
    }

    @Test
    void oneHourTimeframeShouldRetainExistingFreshnessBehavior() {

        MarketPrice candle =
                candleAt(Instant.parse("2026-12-01T00:00:00Z"));

        assertDoesNotThrow(
                () -> service.validateLatestCandleFreshness(
                        candle,
                        "1H",
                        Instant.parse("2026-12-22T16:00:00Z")
                )
        );
    }

    @Test
    void dailyTimeframeShouldRetainExistingFreshnessBehavior() {

        MarketPrice candle =
                candleAt(Instant.parse("2026-12-01T00:00:00Z"));

        assertDoesNotThrow(
                () -> service.validateLatestCandleFreshness(
                        candle,
                        "1D",
                        Instant.parse("2026-12-22T16:00:00Z")
                )
        );
    }

    private void assertFifteenMinuteAccepted(
            Instant candleOpen,
            long secondsAfterOpen) {

        MarketPrice candle = candleAt(candleOpen);

        Instant now = candleOpen.plusSeconds(secondsAfterOpen);

        assertDoesNotThrow(
                () -> service.validateLatestCandleFreshness(
                        candle,
                        "15M",
                        now
                )
        );
    }

    private void assertFifteenMinuteRejected(
            Instant candleOpen,
            long secondsAfterOpen) {

        MarketPrice candle = candleAt(candleOpen);

        Instant now = candleOpen.plusSeconds(secondsAfterOpen);

        assertThrows(
                IllegalStateException.class,
                () -> service.validateLatestCandleFreshness(
                        candle,
                        "15M",
                        now
                )
        );
    }

    private void assertFourHourAccepted(
            Instant candleOpen,
            long secondsAfterOpen) {

        MarketPrice candle = candleAt(candleOpen);

        Instant now = candleOpen.plusSeconds(secondsAfterOpen);

        assertDoesNotThrow(
                () -> service.validateLatestCandleFreshness(
                        candle,
                        "4H",
                        now
                )
        );
    }

    private void assertFourHourRejected(
            Instant candleOpen,
            long secondsAfterOpen) {

        MarketPrice candle = candleAt(candleOpen);

        Instant now = candleOpen.plusSeconds(secondsAfterOpen);

        assertThrows(
                IllegalStateException.class,
                () -> service.validateLatestCandleFreshness(
                        candle,
                        "4H",
                        now
                )
        );
    }

    private MarketPrice candleAt(Instant candleOpen) {

        MarketPrice candle = mock(MarketPrice.class);

        when(candle.getCandleTime()).thenReturn(
                OffsetDateTime.ofInstant(
                        candleOpen,
                        ZoneOffset.UTC
                )
        );

        return candle;
    }
}
