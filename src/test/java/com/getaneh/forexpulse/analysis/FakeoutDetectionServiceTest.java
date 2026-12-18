
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FakeoutDetectionServiceTest {

    private static final OffsetDateTime BASE =
            OffsetDateTime.parse("2026-12-18T08:00:00Z");

    private static final BigDecimal BULLISH_LEVEL =
            new BigDecimal("190");

    private static final BigDecimal BEARISH_LEVEL =
            new BigDecimal("110");

    @Mock
    private LiquidityAnalysisService liquidityAnalysisService;

    @Mock
    private MarketTrendService marketTrendService;

    private FakeoutDetectionService service;

    @BeforeEach
    void setUp() {
        service = new FakeoutDetectionService(
                liquidityAnalysisService,
                marketTrendService
        );
    }

    @Test
    void shouldConfirmBullishFakeoutAfterFreshSellSideSweepAndReclaim() {

        var context = contextWith(successfulBullishCandles());

        var result = service.analyze(
                context,
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BULLISH,
                        BULLISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());
        assertEquals(
                "BULLISH_FAKEOUT_CONFIRMED_AFTER_SELL_SIDE_SWEEP_AND_RECLAIM",
                result.reason()
        );
        assertEquals(BULLISH_LEVEL, result.liquidityLevel());
        assertEquals("XAU/USD", result.symbol());
        assertEquals("15M", result.timeframe());
        assertNotNull(result.analyzedAt());

        verifyNoInteractions(liquidityAnalysisService);
    }

    @Test
    void shouldConfirmBearishFakeoutAfterFreshBuySideSweepAndReclaim() {

        var context = contextWith(
                List.of(
                        candle(2, "105", "108", "102", "106"),
                        candle(1, "108", "112", "106", "109"),
                        candle(0, "115", "118", "112", "116")
                )
        );

        var result = service.analyze(
                context,
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BEARISH,
                        BEARISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());
        assertEquals(
                "BEARISH_FAKEOUT_CONFIRMED_AFTER_BUY_SIDE_SWEEP_AND_RECLAIM",
                result.reason()
        );
        assertEquals(BEARISH_LEVEL, result.liquidityLevel());
    }

    @Test
    void shouldRejectOldBullishSweepOutsideRecentThreeCandles() {

        var candles = List.of(
                candle(4, "194", "198", "192", "196"),
                candle(3, "192", "194", "188", "191"),
                candle(2, "198", "201", "195", "199"),
                candle(1, "199", "202", "196", "200")
        );

        var result = service.analyze(
                contextWith(candles),
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BULLISH,
                        BULLISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertFalse(result.detected());
        assertEquals("BULLISH", result.direction());
        assertEquals(
                "LIQUIDITY_SWEEP_NOT_WITHIN_LAST_3_CANDLES",
                result.reason()
        );
    }

    @Test
    void shouldRejectOldBearishSweepOutsideRecentThreeCandles() {

        var candles = List.of(
                candle(4, "105", "108", "102", "106"),
                candle(3, "108", "112", "106", "109"),
                candle(2, "105", "108", "102", "106"),
                candle(1, "104", "107", "101", "105")
        );

        var result = service.analyze(
                contextWith(candles),
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BEARISH,
                        BEARISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertFalse(result.detected());
        assertEquals(
                "LIQUIDITY_SWEEP_NOT_WITHIN_LAST_3_CANDLES",
                result.reason()
        );
    }

    @Test
    void shouldReturnNeutralWhenLiquidityAnalysisIsNull() {

        var result = service.analyze(
                contextWith(successfulBullishCandles()),
                null
        );

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(
                "LIQUIDITY_ANALYSIS_UNAVAILABLE",
                result.reason()
        );
        assertNull(result.liquidityLevel());
    }

    @Test
    void shouldReturnNeutralWhenLatestSweepIsNull() {

        var result = service.analyze(
                contextWith(successfulBullishCandles()),
                liquidityWith((LiquidityAnalysisService.SweepResult) null)
        );

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(
                "NO_RECENT_LIQUIDITY_SWEEP",
                result.reason()
        );
    }

    @Test
    void shouldReturnNeutralWhenSweepDirectionIsNone() {

        var result = service.analyze(
                contextWith(successfulBullishCandles()),
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.NONE,
                        BULLISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(
                "NO_RECENT_LIQUIDITY_SWEEP",
                result.reason()
        );
    }

    @Test
    void shouldRejectSweepWithMissingLevel() {

        var sweep = new LiquidityAnalysisService.SweepResult(
                LiquidityAnalysisService.SweepDirection.BULLISH,
                null,
                BASE.plusMinutes(1),
                "Test sweep"
        );

        var result = service.analyze(
                contextWith(successfulBullishCandles()),
                liquidityWith(sweep)
        );

        assertFalse(result.detected());
        assertEquals(
                "LIQUIDITY_SWEEP_MISSING_REFERENCE_DATA",
                result.reason()
        );
    }

    @Test
    void shouldRejectSweepWithMissingCandleTime() {

        var sweep = new LiquidityAnalysisService.SweepResult(
                LiquidityAnalysisService.SweepDirection.BULLISH,
                BULLISH_LEVEL,
                null,
                "Test sweep"
        );

        var result = service.analyze(
                contextWith(successfulBullishCandles()),
                liquidityWith(sweep)
        );

        assertFalse(result.detected());
        assertEquals(
                "LIQUIDITY_SWEEP_MISSING_REFERENCE_DATA",
                result.reason()
        );
    }

    @Test
    void shouldReturnInsufficientDataWhenCandlesAreEmpty() {

        var result = service.analyze(
                contextWith(List.of()),
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BULLISH,
                        BULLISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertFalse(result.detected());
        assertEquals(
                "INSUFFICIENT_CANDLE_DATA",
                result.reason()
        );
    }

    @Test
    void shouldRejectWhenSweepCandleIsUnavailable() {

        var result = service.analyze(
                contextWith(successfulBullishCandles()),
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BULLISH,
                        BULLISH_LEVEL,
                        BASE.plusMinutes(10)
                )
        );

        assertFalse(result.detected());
        assertEquals(
                "LIQUIDITY_SWEEP_NOT_WITHIN_LAST_3_CANDLES",
                result.reason()
        );
    }

    @Test
    void shouldRejectBullishSweepWhenPriceDoesNotTradeBelowLevel() {

        var candles = List.of(
                candle(2, "194", "198", "192", "196"),
                candle(1, "192", "194", "191", "192"),
                candle(0, "198", "201", "195", "199")
        );

        var result = service.analyze(
                contextWith(candles),
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BULLISH,
                        BULLISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertFalse(result.detected());
        assertEquals(
                "LIQUIDITY_LEVEL_NOT_GENUINELY_SWEPT",
                result.reason()
        );
    }

    @Test
    void shouldRejectBullishSweepWhenCandleDoesNotReclaimLevel() {

        var candles = List.of(
                candle(2, "185", "188", "180", "184"),
                candle(1, "192", "194", "188", "189"),
                candle(0, "198", "201", "195", "199")
        );

        var result = service.analyze(
                contextWith(candles),
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BULLISH,
                        BULLISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertFalse(result.detected());
        assertEquals(
                "SWEEP_DETECTED_BUT_CANDLE_DID_NOT_CLOSE_BACK_INSIDE_LEVEL",
                result.reason()
        );
    }

    @Test
    void shouldRejectBearishSweepWhenCandleDoesNotReclaimLevel() {

        var candles = List.of(
                candle(2, "115", "118", "112", "116"),
                candle(1, "108", "112", "106", "111"),
                candle(0, "105", "108", "102", "106")
        );

        var result = service.analyze(
                contextWith(candles),
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BEARISH,
                        BEARISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertFalse(result.detected());
        assertEquals(
                "SWEEP_DETECTED_BUT_CANDLE_DID_NOT_CLOSE_BACK_INSIDE_LEVEL",
                result.reason()
        );
    }

    @Test
    void shouldRejectBullishFakeoutWhenLaterCloseInvalidatesReclaim() {

        var candles = List.of(
                candle(2, "190", "193", "187", "189"),
                candle(1, "192", "194", "188", "191"),
                candle(0, "198", "201", "195", "199")
        );

        var result = service.analyze(
                contextWith(candles),
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BULLISH,
                        BULLISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertFalse(result.detected());
        assertEquals(
                "FAKEOUT_RECLAIM_INVALIDATED_BY_LATER_CANDLE_CLOSE",
                result.reason()
        );
    }

    @Test
    void shouldRejectBearishFakeoutWhenLaterCloseInvalidatesReclaim() {

        var candles = List.of(
                candle(2, "110", "113", "107", "111"),
                candle(1, "108", "112", "106", "109"),
                candle(0, "115", "118", "112", "116")
        );

        var result = service.analyze(
                contextWith(candles),
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BEARISH,
                        BEARISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertFalse(result.detected());
        assertEquals(
                "FAKEOUT_RECLAIM_INVALIDATED_BY_LATER_CANDLE_CLOSE",
                result.reason()
        );
    }

    @Test
    void shouldIgnoreInvalidOhlcCandlesWhenBuildingChronologicalCandles() {

        MarketPrice invalidCandle = candle(
                1, "192", "187", "188", "191"
        );

        var context = contextWith(
                List.of(
                        candle(2, "194", "198", "192", "196"),
                        invalidCandle,
                        candle(0, "198", "201", "195", "199")
                )
        );

        var result = service.analyze(
                context,
                liquidityWith(
                        LiquidityAnalysisService.SweepDirection.BULLISH,
                        BULLISH_LEVEL,
                        BASE.plusMinutes(1)
                )
        );

        assertFalse(result.detected());
        assertEquals(
                "INSUFFICIENT_CANDLE_DATA",
                result.reason()
        );
    }

    @Test
    void shouldRejectNullAnalysisContext() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.analyze(null)
        );
    }

    @Test
    void shouldCalculateLiquidityWhenUsingCompatibilityMethod() {

        var context = contextWith(successfulBullishCandles());

        var liquidity = liquidityWith(
                LiquidityAnalysisService.SweepDirection.BULLISH,
                BULLISH_LEVEL,
                BASE.plusMinutes(1)
        );

        when(liquidityAnalysisService.analyze(context))
                .thenReturn(liquidity);

        var result = service.analyze(context);

        assertTrue(result.detected());

        verify(liquidityAnalysisService, times(1))
                .analyze(context);
    }

    @Test
    void shouldReuseSuppliedLiquidityWithoutRecalculatingIt() {

        var context = contextWith(successfulBullishCandles());

        var liquidity = liquidityWith(
                LiquidityAnalysisService.SweepDirection.BULLISH,
                BULLISH_LEVEL,
                BASE.plusMinutes(1)
        );

        var result = service.analyze(context, liquidity);

        assertTrue(result.detected());

        verifyNoInteractions(liquidityAnalysisService);
    }

    @Test
    void shouldRejectBlankSymbol() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.analyze(" ", "15M")
        );

        verifyNoInteractions(marketTrendService);
    }

    @Test
    void shouldRejectBlankTimeframe() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.analyze("XAU/USD", " ")
        );

        verifyNoInteractions(marketTrendService);
    }

    @Test
    void shouldNormalizeSymbolAndTimeframeBeforeAnalyzing() {

        var context = contextWith(successfulBullishCandles());

        when(marketTrendService.analyzeContext("XAU/USD", "15M"))
                .thenReturn(context);

        when(liquidityAnalysisService.analyze(context))
                .thenReturn(
                        liquidityWith(
                                LiquidityAnalysisService.SweepDirection.BULLISH,
                                BULLISH_LEVEL,
                                BASE.plusMinutes(1)
                        )
                );

        var result = service.analyze(" xau/usd ", " 15m ");

        assertTrue(result.detected());

        verify(marketTrendService)
                .analyzeContext("XAU/USD", "15M");
    }

    private MarketTrendService.MarketAnalysisContext contextWith(
            List<MarketPrice> candles) {

        MarketTrendService.TrendResult trend =
                new MarketTrendService.TrendResult(
                        "XAU/USD",
                        "15M",
                        "BULLISH",
                        "STRUCTURE",
                        "NONE",
                        new BigDecimal("200"),
                        new BigDecimal("100"),
                        List.of(),
                        new BigDecimal("150"),
                        BASE.plusMinutes(2),
                        candles.size()
                );

        return new MarketTrendService.MarketAnalysisContext(
                trend,
                candles,
                List.of()
        );
    }

    private List<MarketPrice> successfulBullishCandles() {
        return List.of(
                candle(2, "194", "198", "192", "196"),
                candle(1, "192", "194", "188", "191"),
                candle(0, "198", "201", "195", "199")
        );
    }

    private LiquidityAnalysisService.LiquidityResult liquidityWith(
            LiquidityAnalysisService.SweepDirection direction,
            BigDecimal level,
            OffsetDateTime candleTime) {

        if (direction == null) {
            return liquidityWith(
                    (LiquidityAnalysisService.SweepResult) null
            );
        }

        return liquidityWith(
                new LiquidityAnalysisService.SweepResult(
                        direction,
                        level,
                        candleTime,
                        "Test liquidity sweep"
                )
        );
    }

    private LiquidityAnalysisService.LiquidityResult liquidityWith(
            LiquidityAnalysisService.SweepResult sweep) {

        return new LiquidityAnalysisService.LiquidityResult(
                "XAU/USD",
                "15M",
                List.of(),
                List.of(),
                sweep,
                3,
                BASE
        );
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
