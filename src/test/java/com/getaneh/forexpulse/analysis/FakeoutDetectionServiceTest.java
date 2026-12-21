
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class FakeoutDetectionServiceTest {

    private static final OffsetDateTime BASE =
            OffsetDateTime.parse("2026-12-18T08:00:00Z");

    private FakeoutDetectionService service;

    @BeforeEach
    void setUp() {
        service = new FakeoutDetectionService(
                mock(MarketTrendService.class));
    }

    @Test
    void confirmsBullishFakeoutFromIndividualConfirmedSwingLow() {

        var context = context(
                List.of(
                        candle(2, "103", "106", "102", "104"),
                        candle(1, "101", "104", "98", "102")),
                List.of(swing("LOW", "100", 0)),
                "104");

        var result = service.analyze(context);

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());

        assertEquals(
                "BULLISH_FAKEOUT_CONFIRMED_AFTER_SELL_SIDE_SWEEP_AND_RECLAIM",
                result.reason());

        assertEquals(
                new BigDecimal("50.00"),
                result.confidenceScore());

        assertEquals(
                BASE.plusMinutes(1),
                result.confirmationTime());
    }

    @Test
    void confirmsBearishFakeoutFromIndividualConfirmedSwingHigh() {

        var context = context(
                List.of(
                        candle(2, "197", "199", "194", "196"),
                        candle(1, "199", "202", "196", "198")),
                List.of(swing("HIGH", "200", 0)),
                "196");

        var result = service.analyze(context);

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());

        assertEquals(
                "BEARISH_FAKEOUT_CONFIRMED_AFTER_BUY_SIDE_SWEEP_AND_RECLAIM",
                result.reason());

        assertEquals(
                new BigDecimal("50.00"),
                result.confidenceScore());
    }

    @Test
    void detectsEqualLowPoolAsAnIndependentReferenceLevel() {

        var context = context(
                List.of(
                        candle(3, "103", "105", "102", "104"),
                        candle(2, "101", "104", "98", "102")),
                List.of(
                        swing("LOW", "100", 0),
                        swing("LOW", "100.05", 1)),
                "104");

        var result = service.analyze(context);

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());
    }

    @Test
    void detectsEqualHighPoolAsAnIndependentReferenceLevel() {

        var context = context(
                List.of(
                        candle(3, "197", "198", "194", "196"),
                        candle(2, "199", "202", "196", "198")),
                List.of(
                        swing("HIGH", "200", 0),
                        swing("HIGH", "200.05", 1)),
                "196");

        var result = service.analyze(context);

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());
    }

    @Test
    void laterCloseThroughReclaimedLevelInvalidatesFakeout() {

        var context = context(
                List.of(
                        candle(3, "100", "102", "98", "99"),
                        candle(2, "103", "105", "102", "104"),
                        candle(1, "101", "104", "98", "102")),
                List.of(swing("LOW", "100", 0)),
                "99");

        var result = service.analyze(context);

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(
                "NO_VALID_SWEEP_RECLAIM_PATTERN",
                result.reason());
    }

    @Test
    void doesNotConfirmWithoutConfirmedSwingReference() {

        var context = context(
                List.of(
                        candle(2, "103", "106", "102", "104"),
                        candle(1, "101", "104", "98", "102")),
                List.of(),
                "104");

        assertFalse(service.analyze(context).detected());
    }

    @Test
    void ignoresUnconfirmedSwingReference() {

        var context = context(
                List.of(
                        candle(2, "103", "106", "102", "104"),
                        candle(1, "101", "104", "98", "102")),
                List.of(
                        swingWithStatus(
                                "LOW", "100", 0, "FORMING")),
                "104");

        var result = service.analyze(context);

        assertFalse(result.detected());
        assertEquals(
                "NO_VALID_CONFIRMED_SWING_LEVELS_OR_CANDLES",
                result.reason());
    }

    @Test
    void returnsNeutralWhenBothDirectionsConfirmOnSameCandle() {

        var context = context(
                List.of(
                        candle(1, "100", "202", "98", "150")),
                List.of(
                        swing("HIGH", "200", 0),
                        swing("LOW", "100", 0)),
                "150");

        var result = service.analyze(context);

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(
                "AMBIGUOUS_OPPOSING_FAKEOUTS",
                result.reason());

        assertEquals(
                BigDecimal.ZERO,
                result.confidenceScore());
    }

    private MarketTrendService.MarketAnalysisContext context(
            List<MarketPrice> candles,
            List<MarketTrendService.SwingPoint> swings,
            String latestClose) {

        OffsetDateTime latest = candles.stream()
                .map(MarketPrice::getCandleTime)
                .max(OffsetDateTime::compareTo)
                .orElse(BASE);

        var trend = new MarketTrendService.TrendResult(
                "XAU/USD",
                "15M",
                "NEUTRAL",
                "STRUCTURE",
                "NONE",
                null,
                null,
                swings,
                new BigDecimal(latestClose),
                latest,
                candles.size(),
                BASE);

        return new MarketTrendService.MarketAnalysisContext(
                trend,
                candles,
                swings);
    }

    private MarketTrendService.SwingPoint swing(
            String type,
            String price,
            int minute) {

        return swingWithStatus(type, price, minute, "CONFIRMED");
    }

    private MarketTrendService.SwingPoint swingWithStatus(
            String type,
            String price,
            int minute,
            String status) {

        return new MarketTrendService.SwingPoint(
                type,
                status,
                new BigDecimal(price),
                BASE.plusMinutes(minute));
    }

    private MarketPrice candle(
            int minute,
            String open,
            String high,
            String low,
            String close) {

        MarketPrice candle = new MarketPrice();

        candle.setCandleTime(BASE.plusMinutes(minute));
        candle.setOpen(new BigDecimal(open));
        candle.setHigh(new BigDecimal(high));
        candle.setLow(new BigDecimal(low));
        candle.setClose(new BigDecimal(close));

        return candle;
    }
}
