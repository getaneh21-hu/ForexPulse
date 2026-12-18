
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.analysis.LiquidityAnalysisService.SweepDirection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ShiftDetectionServiceTest {

    private static final OffsetDateTime BASE =
            OffsetDateTime.parse("2026-12-18T08:00:00Z");

    private static final BigDecimal REFERENCE_LOW =
            new BigDecimal("100");

    private static final BigDecimal REFERENCE_HIGH =
            new BigDecimal("200");

    private static final BigDecimal BEARISH_SWEPT_LEVEL =
            new BigDecimal("110");

    private static final BigDecimal BULLISH_SWEPT_LEVEL =
            new BigDecimal("190");

    @Mock
    private MarketTrendService marketTrendService;

    @Mock
    private LiquidityAnalysisService liquidityAnalysisService;

    private ShiftDetectionService shiftDetectionService;

    @BeforeEach
    void setUp() {
        shiftDetectionService = new ShiftDetectionService(
                marketTrendService,
                liquidityAnalysisService
        );
    }

    @Test
    void shouldConfirmBearishShiftAfterFreshBearishSweep() {

        MarketTrendService.MarketAnalysisContext context =
                bullishTrendContext(successfulBearishShiftCandles());

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        context,
                        liquidity(
                                SweepDirection.BEARISH,
                                BASE.plusMinutes(1)
                        )
                );

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());
        assertEquals(
                "STRUCTURAL_SHIFT_CONFIRMED_AFTER_OPPOSITE_LIQUIDITY_SWEEP_AND_SWING_BREAK",
                result.reason()
        );
        assertEquals(REFERENCE_LOW, result.referenceLevel());
    }

    @Test
    void shouldConfirmBullishShiftAfterFreshBullishSweep() {

        MarketTrendService.MarketAnalysisContext context =
                bearishTrendContext(successfulBullishShiftCandles());

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        context,
                        liquidity(
                                SweepDirection.BULLISH,
                                BASE.plusMinutes(1)
                        )
                );

        assertTrue(
                result.detected(),
                "Reason: " + result.reason()
                        + ", direction: " + result.direction()
        );

        assertEquals("BULLISH", result.direction());
        assertEquals(
                "STRUCTURAL_SHIFT_CONFIRMED_AFTER_OPPOSITE_LIQUIDITY_SWEEP_AND_SWING_BREAK",
                result.reason()
        );
        assertEquals(REFERENCE_HIGH, result.referenceLevel());
    }

    @Test
    void shouldConfirmShiftWhenPreviousTrendIsNeutral() {

        MarketTrendService.MarketAnalysisContext context =
                trendContext(
                        "NEUTRAL",
                        swing("LOW", REFERENCE_LOW, BASE),
                        swing("HIGH", REFERENCE_HIGH, BASE),
                        successfulBearishShiftCandles()
                );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        context,
                        liquidity(
                                SweepDirection.BEARISH,
                                BASE.plusMinutes(1)
                        )
                );

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());
    }

    @Test
    void shouldNotDependOnPreviousTrendDirection() {

        MarketTrendService.MarketAnalysisContext context =
                bullishTrendContext(successfulBullishShiftCandles());

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        context,
                        liquidity(
                                SweepDirection.BULLISH,
                                BASE.plusMinutes(1)
                        )
                );

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());
    }

    @Test
    void shouldRejectWhenLiquidityResultIsNull() {

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        bullishTrendContext(successfulBearishShiftCandles()),
                        null
                );

        assertFalse(result.detected());
        assertEquals("NEUTRAL", result.direction());
        assertEquals("NO_LIQUIDITY_SWEEP", result.reason());
    }

    @Test
    void shouldRejectWhenLatestSweepIsNull() {

        LiquidityAnalysisService.LiquidityResult liquidity =
                new LiquidityAnalysisService.LiquidityResult(
                        "XAU/USD",
                        "15M",
                        List.of(),
                        List.of(),
                        null,
                        4,
                        BASE
                );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        bullishTrendContext(successfulBearishShiftCandles()),
                        liquidity
                );

        assertFalse(result.detected());
        assertEquals("NO_LIQUIDITY_SWEEP", result.reason());
    }

    @Test
    void shouldRejectSweepWithMissingReferenceData() {

        LiquidityAnalysisService.SweepResult sweep =
                new LiquidityAnalysisService.SweepResult(
                        SweepDirection.BEARISH,
                        null,
                        BASE.plusMinutes(1),
                        "Missing swept level"
                );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        bullishTrendContext(successfulBearishShiftCandles()),
                        liquidity(sweep)
                );

        assertFalse(result.detected());
        assertEquals(
                "LIQUIDITY_SWEEP_MISSING_REFERENCE_DATA",
                result.reason()
        );
    }

    @Test
    void shouldRejectWhenRequiredReferenceSwingIsMissing() {

        MarketTrendService.MarketAnalysisContext context =
                trendContext(
                        "BULLISH",
                        null,
                        swing("HIGH", REFERENCE_HIGH, BASE),
                        successfulBearishShiftCandles()
                );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        context,
                        liquidity(
                                SweepDirection.BEARISH,
                                BASE.plusMinutes(1)
                        )
                );

        assertFalse(result.detected());
        assertEquals(
                "NO_CONFIRMED_OPPOSITE_SWING_FOR_SHIFT",
                result.reason()
        );
    }

    @Test
    void shouldRejectWhenReferenceSwingDoesNotPrecedeSweep() {

        MarketTrendService.MarketAnalysisContext context =
                trendContext(
                        "BULLISH",
                        swing(
                                "LOW",
                                REFERENCE_LOW,
                                BASE.plusMinutes(1)
                        ),
                        swing("HIGH", REFERENCE_HIGH, BASE),
                        successfulBearishShiftCandles()
                );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        context,
                        liquidity(
                                SweepDirection.BEARISH,
                                BASE.plusMinutes(1)
                        )
                );

        assertFalse(result.detected());
        assertEquals(
                "REFERENCE_SWING_DOES_NOT_PRECEDE_LIQUIDITY_SWEEP",
                result.reason()
        );
    }

    @Test
    void shouldRejectWhenReferenceSwingIsTooOld() {

        List<MarketPrice> candles = new ArrayList<>();

        for (int minute = 0; minute <= 22; minute++) {

            if (minute == 21) {
                // Bearish liquidity sweep:
                // High exceeds 110 and close reclaims below 110.
                candles.add(candle(
                        minute,
                        "108",
                        "112",
                        "107",
                        "109"
                ));
            } else {
                candles.add(candle(
                        minute,
                        "101",
                        "105",
                        "99",
                        "102"
                ));
            }
        }

        MarketTrendService.MarketAnalysisContext context =
                trendContext(
                        "BULLISH",
                        swing(
                                "LOW",
                                REFERENCE_LOW,
                                BASE
                        ),
                        swing("HIGH", REFERENCE_HIGH, BASE),
                        candles
                );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        context,
                        liquidity(
                                SweepDirection.BEARISH,
                                BASE.plusMinutes(21)
                        )
                );

        assertFalse(result.detected());
        assertEquals("REFERENCE_SWING_TOO_OLD", result.reason());
    }

    @Test
    void shouldRejectWhenThereAreInsufficientValidCandles() {

        List<MarketPrice> candles = List.of(
                candle(2, "102", "104", "97", "98"),
                candle(1, "108", "112", "107", "109")
        );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        bullishTrendContext(candles),
                        liquidity(
                                SweepDirection.BEARISH,
                                BASE.plusMinutes(1)
                        )
                );

        assertFalse(result.detected());
        assertEquals("INSUFFICIENT_VALID_CANDLES", result.reason());
    }

    @Test
    void shouldRejectWhenSweepCandleIsOutsideRecentWindow() {

        List<MarketPrice> candles = List.of(
                candle(3, "102", "104", "97", "98"),
                candle(2, "108", "112", "107", "109"),
                candle(1, "101", "105", "99", "102"),
                candle(0, "103", "106", "101", "104")
        );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        bullishTrendContext(candles),
                        liquidity(
                                SweepDirection.BEARISH,
                                BASE
                        )
                );

        assertFalse(result.detected());
        assertEquals(
                "LIQUIDITY_SWEEP_NOT_WITHIN_LAST_3_CANDLES",
                result.reason()
        );
    }

    @Test
    void shouldRejectWhenSweepCandleIsUnavailable() {

        List<MarketPrice> candles = List.of(
                candle(0, "101", "105", "99", "102"),
                candle(2, "102", "104", "97", "98"),
                candle(3, "97", "99", "95", "96")
        );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        bullishTrendContext(candles),
                        liquidity(
                                SweepDirection.BEARISH,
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
    void shouldRejectWhenLiquidityLevelWasNotGenuinelySwept() {

        List<MarketPrice> candles = List.of(
                candle(0, "101", "105", "99", "102"),
                candle(1, "106", "109", "104", "108"),
                candle(2, "102", "104", "97", "98")
        );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        bullishTrendContext(candles),
                        liquidity(
                                SweepDirection.BEARISH,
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
    void shouldRejectWhenSweepCandleDoesNotReclaimLiquidityLevel() {

        List<MarketPrice> candles = List.of(
                candle(0, "101", "105", "99", "102"),
                candle(1, "108", "115", "107", "112"),
                candle(2, "102", "104", "97", "98")
        );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        bullishTrendContext(candles),
                        liquidity(
                                SweepDirection.BEARISH,
                                BASE.plusMinutes(1)
                        )
                );

        assertFalse(result.detected());
        assertEquals(
                "SWEEP_CANDLE_DID_NOT_RECLAIM_LIQUIDITY_LEVEL",
                result.reason()
        );
    }

    @Test
    void shouldRejectOppositeSweepWithoutFreshStructuralBreak() {

        List<MarketPrice> candles = List.of(
                candle(0, "101", "105", "99", "102"),
                candle(1, "108", "112", "107", "109"),
                candle(2, "105", "108", "103", "105"),
                candle(3, "104", "107", "102", "103")
        );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        bullishTrendContext(candles),
                        liquidity(
                                SweepDirection.BEARISH,
                                BASE.plusMinutes(1)
                        )
                );

        assertFalse(result.detected());
        assertEquals(
                "OPPOSITE_SWEEP_WITHOUT_POST_SWEEP_STRUCTURAL_BREAK",
                result.reason()
        );
    }

    @Test
    void shouldRejectWhenStructuralBreakHappenedBeforeSweep() {

        List<MarketPrice> candles = List.of(
                candle(3, "105", "108", "103", "105"),
                candle(2, "108", "112", "107", "109"),
                candle(1, "102", "104", "97", "98"),
                candle(0, "101", "105", "99", "102")
        );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        bullishTrendContext(candles),
                        liquidity(
                                SweepDirection.BEARISH,
                                BASE.plusMinutes(2)
                        )
                );

        assertFalse(result.detected());
        assertEquals(
                "OPPOSITE_SWEEP_WITHOUT_POST_SWEEP_STRUCTURAL_BREAK",
                result.reason()
        );
    }

    @Test
    void shouldRejectShiftWhenLaterCloseInvalidatesStructuralBreak() {

        List<MarketPrice> candles = List.of(
                candle(0, "101", "105", "99", "102"),
                candle(1, "108", "112", "107", "109"),
                candle(2, "102", "104", "97", "98"),
                candle(3, "99", "103", "98", "101")
        );

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(
                        bullishTrendContext(candles),
                        liquidity(
                                SweepDirection.BEARISH,
                                BASE.plusMinutes(1)
                        )
                );

        assertFalse(result.detected());
        assertEquals(
                "STRUCTURAL_BREAK_INVALIDATED_BY_LATER_CLOSE",
                result.reason()
        );
    }

    @Test
    void shouldRejectNullAnalysisContext() {

        assertThrows(
                IllegalArgumentException.class,
                () -> shiftDetectionService.analyze(null)
        );
    }

    @Test
    void shouldUseLiquidityServiceWhenAnalyzingContextDirectly() {

        MarketTrendService.MarketAnalysisContext context =
                bullishTrendContext(successfulBearishShiftCandles());

        LiquidityAnalysisService.LiquidityResult liquidity =
                liquidity(
                        SweepDirection.BEARISH,
                        BASE.plusMinutes(1)
                );

        when(liquidityAnalysisService.analyze(context))
                .thenReturn(liquidity);

        ShiftDetectionService.ShiftResult result =
                shiftDetectionService.analyze(context);

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());

        verify(liquidityAnalysisService).analyze(context);
    }

    private List<MarketPrice> successfulBearishShiftCandles() {
        return List.of(
                candle(2, "102", "104", "97", "98"),
                candle(1, "108", "112", "107", "109"),
                candle(0, "101", "105", "99", "102")
        );
    }

    private List<MarketPrice> successfulBullishShiftCandles() {
        return List.of(
                candle(2, "198", "203", "197", "202"),
                candle(1, "192", "194", "188", "191"),
                candle(0, "198", "201", "195", "199")
        );
    }

    private MarketTrendService.MarketAnalysisContext bullishTrendContext(
            List<MarketPrice> candles) {

        return trendContext(
                "BULLISH",
                swing("LOW", REFERENCE_LOW, BASE),
                swing("HIGH", REFERENCE_HIGH, BASE),
                candles
        );
    }

    private MarketTrendService.MarketAnalysisContext bearishTrendContext(
            List<MarketPrice> candles) {

        return trendContext(
                "BEARISH",
                swing("LOW", REFERENCE_LOW, BASE),
                swing("HIGH", REFERENCE_HIGH, BASE),
                candles
        );
    }

    private MarketTrendService.MarketAnalysisContext trendContext(
            String direction,
            MarketTrendService.SwingPoint latestSwingLow,
            MarketTrendService.SwingPoint latestSwingHigh,
            List<MarketPrice> candles) {

        OffsetDateTime latestCandleTime = candles.stream()
                .map(MarketPrice::getCandleTime)
                .max(OffsetDateTime::compareTo)
                .orElse(BASE);

        MarketTrendService.TrendResult trend =
                new MarketTrendService.TrendResult(
                        "XAU/USD",
                        "15M",
                        direction,
                        "STRUCTURE",
                        "NONE",
                        latestSwingHigh,
                        latestSwingLow,
                        List.of(),
                        new BigDecimal("150"),
                        latestCandleTime,
                        candles.size(),
                        BASE
                );

        return new MarketTrendService.MarketAnalysisContext(
                trend,
                candles,
                List.of()
        );
    }

    private MarketTrendService.SwingPoint swing(
            String type,
            BigDecimal price,
            OffsetDateTime time) {

        return new MarketTrendService.SwingPoint(
                type,
                "CONFIRMED",
                price,
                time
        );
    }

    private LiquidityAnalysisService.LiquidityResult liquidity(
            SweepDirection direction,
            OffsetDateTime sweepTime) {

        BigDecimal sweptLevel =
                direction == SweepDirection.BULLISH
                        ? BULLISH_SWEPT_LEVEL
                        : BEARISH_SWEPT_LEVEL;

        return liquidity(
                new LiquidityAnalysisService.SweepResult(
                        direction,
                        sweptLevel,
                        sweepTime,
                        "Test liquidity sweep"
                )
        );
    }

    private LiquidityAnalysisService.LiquidityResult liquidity(
            LiquidityAnalysisService.SweepResult sweep) {

        return new LiquidityAnalysisService.LiquidityResult(
                "XAU/USD",
                "15M",
                List.of(),
                List.of(),
                sweep,
                4,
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
