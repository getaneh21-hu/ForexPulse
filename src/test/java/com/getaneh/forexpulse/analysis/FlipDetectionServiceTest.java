
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.analysis.MarketTrendService.MarketAnalysisContext;
import com.getaneh.forexpulse.analysis.MarketTrendService.TrendResult;
import com.getaneh.forexpulse.entity.MarketPrice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FlipDetectionServiceTest {

    private static final String STRATEGY_ID =
            "SUPPORT_RESISTANCE_ROLE_REVERSAL";

    private static final String STRATEGY_NAME =
            "ForexPulse Support and Resistance Role Reversal";

    private FlipDetectionService flipDetectionService;
    private MarketAnalysisContext context;
    private TrendResult trend;

    private final OffsetDateTime now = OffsetDateTime.now();

    @BeforeEach
    void setUp() {

        MarketTrendService marketTrendService =
                mock(MarketTrendService.class);

        SupportResistanceService supportResistanceService =
                mock(SupportResistanceService.class);

        flipDetectionService = new FlipDetectionService(
                marketTrendService,
                supportResistanceService
        );

        context = mock(MarketAnalysisContext.class);
        trend = mock(TrendResult.class);

        when(context.trend()).thenReturn(trend);
        when(context.candlesNewestFirst()).thenReturn(recentCandles());

        when(trend.symbol()).thenReturn("XAU/USD");
        when(trend.timeframe()).thenReturn("15M");
    }

    @Test
    void shouldDetectBullishResistanceToSupportFlip() {

        when(trend.latestClose()).thenReturn(bd("2705"));

        SupportResistanceService.PriceLevel resistance =
                level(SupportResistanceService.LevelType.RESISTANCE,
                        "2698", "2702", "2700");

        SupportResistanceService.RoleReversal reversal =
                reversal(
                        SupportResistanceService.RoleReversalDirection.RESISTANCE_TO_SUPPORT,
                        resistance,
                        now
                );

        FlipDetectionService.FlipResult result =
                flipDetectionService.analyze(
                        context, emptyLevels(), reversalResult(reversal)
                );

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());
        assertEquals(
                "ROLE_REVERSAL_CONFIRMED_AND_LATEST_CLOSE_HOLDS_FLIPPED_LEVEL",
                result.reason()
        );
        assertEquals(bd("2705"), result.latestClose());
        assertEquals(resistance, result.brokenLevel());

        assertStrategyMetadata(result);
        assertEquals(now, result.confirmationTime());
        assertEquals(new BigDecimal("50.00"), result.confidenceScore());
    }

    @Test
    void shouldDetectBearishSupportToResistanceFlip() {

        when(trend.latestClose()).thenReturn(bd("2680"));

        SupportResistanceService.PriceLevel support =
                level(SupportResistanceService.LevelType.SUPPORT,
                        "2698", "2702", "2700");

        SupportResistanceService.RoleReversal reversal =
                reversal(
                        SupportResistanceService.RoleReversalDirection.SUPPORT_TO_RESISTANCE,
                        support,
                        now
                );

        FlipDetectionService.FlipResult result =
                flipDetectionService.analyze(
                        context, emptyLevels(), reversalResult(reversal)
                );

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());
        assertEquals(
                "ROLE_REVERSAL_CONFIRMED_AND_LATEST_CLOSE_HOLDS_FLIPPED_LEVEL",
                result.reason()
        );
        assertEquals(bd("2680"), result.latestClose());
        assertEquals(support, result.brokenLevel());

        assertStrategyMetadata(result);
        assertEquals(now, result.confirmationTime());
        assertEquals(new BigDecimal("50.00"), result.confidenceScore());
    }

    @Test
    void shouldRejectBullishFlipWhenLatestCloseDoesNotHoldLevel() {

        when(trend.latestClose()).thenReturn(bd("2695"));

        SupportResistanceService.PriceLevel resistance =
                level(SupportResistanceService.LevelType.RESISTANCE,
                        "2698", "2702", "2700");

        SupportResistanceService.RoleReversal reversal =
                reversal(
                        SupportResistanceService.RoleReversalDirection.RESISTANCE_TO_SUPPORT,
                        resistance,
                        now
                );

        FlipDetectionService.FlipResult result =
                flipDetectionService.analyze(
                        context, emptyLevels(), reversalResult(reversal)
                );

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(
                "ROLE_REVERSAL_DETECTED_BUT_LATEST_CLOSE_DID_NOT_HOLD_FLIPPED_LEVEL",
                result.reason()
        );

        assertStrategyMetadata(result);
        assertNull(result.confirmationTime());
        assertEquals(BigDecimal.ZERO, result.confidenceScore());
    }

    @Test
    void shouldInvalidateFlipWhenAnyLaterCandleClosesBackThroughLevel() {

        when(trend.latestClose()).thenReturn(bd("2695"));

        when(context.candlesNewestFirst()).thenReturn(List.of(
                candle(now, "2700", "2705", "2690", "2695"),
                candle(now.minusMinutes(15), "2701", "2708", "2699", "2705"),
                candle(now.minusMinutes(30), "2690", "2702", "2688", "2701"),
                candle(now.minusMinutes(45), "2688", "2698", "2685", "2690")
        ));

        var resistance = level(
                SupportResistanceService.LevelType.RESISTANCE,
                "2698", "2702", "2700"
        );

        var reversal = reversal(
                SupportResistanceService.RoleReversalDirection.RESISTANCE_TO_SUPPORT,
                resistance,
                now.minusMinutes(15)
        );

        var result = flipDetectionService.analyze(
                context, emptyLevels(), reversalResult(reversal)
        );

        assertFalse(result.detected());
        assertEquals(
                "ROLE_REVERSAL_INVALIDATED_BY_LATER_CLOSE_THROUGH_FLIPPED_LEVEL",
                result.reason()
        );

        assertStrategyMetadata(result);
        assertNull(result.confirmationTime());
        assertEquals(BigDecimal.ZERO, result.confidenceScore());
    }

    @Test
    void shouldReturnNeutralWhenNoConfirmedReversalExists() {

        when(trend.latestClose()).thenReturn(bd("2705"));

        FlipDetectionService.FlipResult result =
                flipDetectionService.analyze(
                        context,
                        emptyLevels(),
                        new SupportResistanceService.RoleReversalResult(
                                "XAU/USD", "15M", List.of(), now
                        )
                );

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(
                "NO_VALID_ROLE_REVERSAL_IN_AVAILABLE_CANDLE_HISTORY",
                result.reason()
        );

        assertStrategyMetadata(result);
        assertNull(result.confirmationTime());
        assertEquals(BigDecimal.ZERO, result.confidenceScore());
    }

    @Test
    void shouldSelectMostRecentFreshReversal() {

        when(trend.latestClose()).thenReturn(bd("2680"));

        SupportResistanceService.PriceLevel oldResistance =
                level(SupportResistanceService.LevelType.RESISTANCE,
                        "2698", "2702", "2700");

        SupportResistanceService.PriceLevel recentSupport =
                level(SupportResistanceService.LevelType.SUPPORT,
                        "2698", "2702", "2700");

        SupportResistanceService.RoleReversal olderBullish =
                reversal(
                        SupportResistanceService.RoleReversalDirection.RESISTANCE_TO_SUPPORT,
                        oldResistance,
                        now.minusHours(2)
                );

        SupportResistanceService.RoleReversal newerBearish =
                reversal(
                        SupportResistanceService.RoleReversalDirection.SUPPORT_TO_RESISTANCE,
                        recentSupport,
                        now
                );

        FlipDetectionService.FlipResult result =
                flipDetectionService.analyze(
                        context,
                        emptyLevels(),
                        new SupportResistanceService.RoleReversalResult(
                                "XAU/USD",
                                "15M",
                                List.of(olderBullish, newerBearish),
                                now
                        )
                );

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());
        assertEquals(recentSupport, result.brokenLevel());

        assertStrategyMetadata(result);
        assertEquals(now, result.confirmationTime());
        assertEquals(new BigDecimal("50.00"), result.confidenceScore());
    }

    @Test
    void shouldIgnoreHistoricalReversalOutsideAvailableCandleHistory() {

        when(trend.latestClose()).thenReturn(bd("2705"));

        SupportResistanceService.PriceLevel resistance =
                level(SupportResistanceService.LevelType.RESISTANCE,
                        "2698", "2702", "2700");

        SupportResistanceService.RoleReversal oldReversal =
                reversal(
                        SupportResistanceService.RoleReversalDirection.RESISTANCE_TO_SUPPORT,
                        resistance,
                        now.minusHours(2)
                );

        FlipDetectionService.FlipResult result =
                flipDetectionService.analyze(
                        context,
                        emptyLevels(),
                        reversalResult(oldReversal)
                );

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(
                "NO_VALID_ROLE_REVERSAL_IN_AVAILABLE_CANDLE_HISTORY",
                result.reason()
        );

        assertStrategyMetadata(result);
        assertNull(result.confirmationTime());
        assertEquals(BigDecimal.ZERO, result.confidenceScore());
    }

    @Test
    void shouldReturnNeutralWhenLatestCloseIsUnavailable() {

        when(trend.latestClose()).thenReturn(null);

        FlipDetectionService.FlipResult result =
                flipDetectionService.analyze(
                        context, emptyLevels(), reversalResult()
                );

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals("LATEST_CLOSE_UNAVAILABLE", result.reason());

        assertStrategyMetadata(result);
        assertNull(result.confirmationTime());
        assertEquals(BigDecimal.ZERO, result.confidenceScore());
    }

    @Test
    void shouldReturnNeutralWhenSupportResistanceDataIsUnavailable() {

        when(trend.latestClose()).thenReturn(bd("2705"));

        FlipDetectionService.FlipResult result =
                flipDetectionService.analyze(
                        context, null, reversalResult()
                );

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(
                "SUPPORT_RESISTANCE_DATA_UNAVAILABLE",
                result.reason()
        );

        assertStrategyMetadata(result);
        assertNull(result.confirmationTime());
        assertEquals(BigDecimal.ZERO, result.confidenceScore());
    }

    @Test
    void shouldRejectInvalidAnalysisContext() {

        assertThrows(
                IllegalArgumentException.class,
                () -> flipDetectionService.analyze(
                        (MarketAnalysisContext) null
                )
        );
    }

    private void assertStrategyMetadata(
            FlipDetectionService.FlipResult result) {

        assertEquals(STRATEGY_ID, result.strategyId());
        assertEquals(STRATEGY_NAME, result.strategyName());
        assertNotNull(result.analyzedAt());
    }

    private List<MarketPrice> recentCandles() {

        return List.of(
                candle(now, "2700", "2710", "2690", "2705"),
                candle(now.minusMinutes(15), "2690", "2700", "2680", "2695"),
                candle(now.minusMinutes(30), "2680", "2695", "2675", "2690")
        );
    }

    private MarketPrice candle(
            OffsetDateTime time,
            String open,
            String high,
            String low,
            String close) {

        MarketPrice candle = new MarketPrice();
        candle.setTimeframe("15M");
        candle.setCandleTime(time);
        candle.setOpen(bd(open));
        candle.setHigh(bd(high));
        candle.setLow(bd(low));
        candle.setClose(bd(close));
        candle.setSourceTimestamp(time);
        candle.setRetrievedAt(time);
        return candle;
    }

    private SupportResistanceService.PriceLevel level(
            SupportResistanceService.LevelType type,
            String lower,
            String upper,
            String average) {

        return new SupportResistanceService.PriceLevel(
                type, bd(lower), bd(upper), bd(average), 3
        );
    }

    private SupportResistanceService.RoleReversal reversal(
            SupportResistanceService.RoleReversalDirection direction,
            SupportResistanceService.PriceLevel level,
            OffsetDateTime confirmationTime) {

        return new SupportResistanceService.RoleReversal(
                direction,
                level,
                confirmationTime.minusMinutes(30),
                confirmationTime.minusMinutes(15),
                confirmationTime,
                "Confirmed role reversal test."
        );
    }

    private SupportResistanceService.SupportResistanceResult emptyLevels() {

        return new SupportResistanceService.SupportResistanceResult(
                "XAU/USD", "15M",
                List.of(), List.of(),
                null, null, null, null,
                3, bd("2700"), now, now
        );
    }

    private SupportResistanceService.RoleReversalResult reversalResult(
            SupportResistanceService.RoleReversal... reversals) {

        return new SupportResistanceService.RoleReversalResult(
                "XAU/USD", "15M", List.of(reversals), now
        );
    }

    private BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
