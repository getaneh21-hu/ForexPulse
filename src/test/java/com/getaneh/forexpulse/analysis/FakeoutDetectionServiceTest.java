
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

    private static final String STRATEGY_ID =
            "LIQUIDITY_SWEEP_RECLAIM";

    private static final String STRATEGY_NAME =
            "ForexPulse Liquidity Sweep and Reclaim";

    private static final OffsetDateTime BASE =
            OffsetDateTime.parse("2026-12-18T08:00:00Z");

    private FakeoutDetectionService service;

    @BeforeEach
    void setUp() {
        service = new FakeoutDetectionService(
                mock(MarketTrendService.class));
    }

    @Test
    void confirmsBullishFakeoutWithBasicConfidence() {

        var context = context(
                List.of(
                        candle(1, "101", "110", "98", "100.5")),
                List.of(swing("LOW", "100", 0)));

        var result = service.analyze(context);

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());

        assertEquals(
                "BULLISH_FAKEOUT_CONFIRMED_AFTER_SELL_SIDE_SWEEP_AND_RECLAIM",
                result.reason());

        assertEquals(new BigDecimal("50.00"), result.confidenceScore());
        assertEquals(BASE.plusMinutes(1), result.confirmationTime());

        assertStrategyMetadata(result);

        assertEquals(new BigDecimal("100"), result.liquidityLevel());
        assertEquals(new BigDecimal("98"), result.sweepPrice());
        assertEquals(new BigDecimal("100.5"), result.reclaimClosePrice());
    }

    @Test
    void confirmsBearishFakeoutWithBasicConfidence() {

        var context = context(
                List.of(
                        candle(1, "199", "202", "190", "199.5")),
                List.of(swing("HIGH", "200", 0)));

        var result = service.analyze(context);

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());
        assertEquals(new BigDecimal("50.00"), result.confidenceScore());

        assertEquals(BASE.plusMinutes(1), result.confirmationTime());
        assertStrategyMetadata(result);

        assertEquals(new BigDecimal("200"), result.liquidityLevel());
        assertEquals(new BigDecimal("202"), result.sweepPrice());
        assertEquals(new BigDecimal("199.5"), result.reclaimClosePrice());
    }

    @Test
    void assignsSixtyPercentWhenReclaimStrengthIsAtLeastTwentyFivePercent() {

        var context = context(
                List.of(
                        candle(1, "101", "104", "98", "102")),
                List.of(swing("LOW", "100", 0)));

        var result = service.analyze(context);

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());
        assertEquals(new BigDecimal("60.00"), result.confidenceScore());
        assertEquals(BASE.plusMinutes(1), result.confirmationTime());

        assertStrategyMetadata(result);
    }

    @Test
    void assignsSeventyPercentAfterOneFollowThroughClose() {

        var context = context(
                List.of(
                        candle(2, "102", "104", "99", "103"),
                        candle(1, "101", "104", "98", "102")),
                List.of(swing("LOW", "100", 0)));

        var result = service.analyze(context);

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());
        assertEquals(new BigDecimal("70.00"), result.confidenceScore());

        // Confirmation remains the original reclaim candle.
        assertEquals(BASE.plusMinutes(1), result.confirmationTime());

        assertStrategyMetadata(result);
    }

    @Test
    void assignsEightyPercentAfterTwoFollowThroughCloses() {

        var context = context(
                List.of(
                        candle(3, "103", "105", "102", "104"),
                        candle(2, "102", "104", "99", "103"),
                        candle(1, "101", "104", "98", "102")),
                List.of(swing("LOW", "100", 0)));

        var result = service.analyze(context);

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());
        assertEquals(new BigDecimal("80.00"), result.confidenceScore());
        assertEquals(BASE.plusMinutes(1), result.confirmationTime());

        assertStrategyMetadata(result);
    }

    @Test
    void assignsNinetyPercentWhenPriceBreaksReclaimCandleHigh() {

        var context = context(
                List.of(
                        candle(5, "105", "107", "104", "106"),
                        candle(4, "104", "106", "103", "105"),
                        candle(3, "103", "105", "102", "104"),
                        candle(2, "102", "104", "99", "103"),
                        candle(1, "101", "104", "98", "102")),
                List.of(swing("LOW", "100", 0)));

        var result = service.analyze(context);

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());
        assertEquals(new BigDecimal("90.00"), result.confidenceScore());
        assertEquals(BASE.plusMinutes(1), result.confirmationTime());

        assertStrategyMetadata(result);
    }

    @Test
    void doesNotCreateSyntheticEqualLowLiquidityLevel() {

        var context = context(
                List.of(
                        candle(3, "103", "105", "102", "104"),
                        candle(2, "101", "104", "98", "102")),
                List.of(
                        swing("LOW", "100", 0),
                        swing("LOW", "100.05", 1)));

        var result = service.analyze(context);

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());

        assertStrategyMetadata(result);

        // The reported level must be an actual swing price.
        assertTrue(
                result.liquidityLevel().compareTo(new BigDecimal("100")) == 0
                        || result.liquidityLevel()
                        .compareTo(new BigDecimal("100.05")) == 0);
    }

    @Test
    void laterCloseThroughReclaimedLevelInvalidatesFakeout() {

        var context = context(
                List.of(
                        candle(3, "100", "102", "98", "99"),
                        candle(2, "103", "105", "102", "104"),
                        candle(1, "101", "104", "98", "102")),
                List.of(swing("LOW", "100", 0)));

        var result = service.analyze(context);

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(
                "NO_VALID_SWEEP_RECLAIM_PATTERN",
                result.reason());
        assertEquals(BigDecimal.ZERO, result.confidenceScore());

        assertUndetectedMetadata(result);
    }

    @Test
    void doesNotConfirmWithoutConfirmedSwingReference() {

        var context = context(
                List.of(
                        candle(2, "103", "106", "102", "104"),
                        candle(1, "101", "104", "98", "102")),
                List.of());

        var result = service.analyze(context);

        assertFalse(result.detected());
        assertUndetectedMetadata(result);
    }

    @Test
    void ignoresUnconfirmedSwingReference() {

        var context = context(
                List.of(
                        candle(2, "103", "106", "102", "104"),
                        candle(1, "101", "104", "98", "102")),
                List.of(
                        swingWithStatus("LOW", "100", 0, "FORMING")));

        var result = service.analyze(context);

        assertFalse(result.detected());
        assertEquals(
                "NO_VALID_CONFIRMED_SWING_LEVELS_OR_CANDLES",
                result.reason());

        assertUndetectedMetadata(result);
    }

    @Test
    void returnsNeutralWhenBothDirectionsConfirmOnSameCandle() {

        var context = context(
                List.of(candle(1, "100", "202", "98", "150")),
                List.of(
                        swing("HIGH", "200", 0),
                        swing("LOW", "100", 0)));

        var result = service.analyze(context);

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(
                "AMBIGUOUS_OPPOSING_FAKEOUTS",
                result.reason());
        assertEquals(BigDecimal.ZERO, result.confidenceScore());

        assertUndetectedMetadata(result);
    }

    private void assertStrategyMetadata(
            FakeoutDetectionService.FakeoutResult result) {

        assertEquals(STRATEGY_ID, result.strategyId());
        assertEquals(STRATEGY_NAME, result.strategyName());
        assertNotNull(result.analyzedAt());
    }

    private void assertUndetectedMetadata(
            FakeoutDetectionService.FakeoutResult result) {

        assertStrategyMetadata(result);
        assertNull(result.confirmationTime());
        assertEquals(BigDecimal.ZERO, result.confidenceScore());
    }

    private MarketTrendService.MarketAnalysisContext context(
            List<MarketPrice> candles,
            List<MarketTrendService.SwingPoint> swings) {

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
                candles.isEmpty()
                        ? null
                        : candles.get(0).getClose(),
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
