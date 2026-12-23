
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ShiftDetectionServiceTest {

    private static final String STRATEGY_ID =
            "SUPPORT_RESISTANCE_STRUCTURAL_SHIFT";

    private static final String STRATEGY_NAME =
            "ForexPulse Support and Resistance Structural Shift";

    private static final OffsetDateTime BASE =
            OffsetDateTime.parse("2026-12-18T08:00:00Z");

    private ShiftDetectionService service;

    @BeforeEach
    void setUp() {
        service = new ShiftDetectionService(
                mock(MarketTrendService.class),
                mock(SupportResistanceService.class)
        );
    }

    @Test
    void confirmsBullishShiftByBreakingResistanceWithoutLiquiditySweep() {

        var context = context(List.of(
                candle(0, "195", "198", "190", "194"),
                candle(1, "190", "205", "188", "202")
        ), "202");

        var levels = levels(
                List.of(),
                List.of(priceLevel(
                        SupportResistanceService.LevelType.RESISTANCE,
                        "200"
                ))
        );

        var result = service.analyze(context, levels);

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());
        assertEquals(
                "BULLISH_STRUCTURAL_SHIFT_CONFIRMED_BY_RESISTANCE_BREAK",
                result.reason()
        );
        assertEquals(new BigDecimal("200"), result.referenceLevel());

        assertConfirmedMetadata(result, "BULLISH", BASE.plusMinutes(1));
    }

    @Test
    void bearishShiftMustCloseBelowEntireSupportZone() {

        var context = context(List.of(
                candle(0, "103", "106", "101", "104"),
                candle(1, "104", "105", "101", "102")
        ), "102");

        var support = new SupportResistanceService.PriceLevel(
                SupportResistanceService.LevelType.SUPPORT,
                bd("100"),
                bd("105"),
                bd("102.5"),
                3
        );

        var result = service.analyze(
                context,
                levels(List.of(support), List.of())
        );

        assertFalse(result.detected());

        assertEquals(
                "NO_CONFIRMED_SUPPORT_RESISTANCE_BREAK",
                result.reason()
        );

        assertUndetectedMetadata(result);
    }

    @Test
    void confirmsBearishShiftByBreakingSupportWithoutLiquiditySweep() {

        var context = context(List.of(
                candle(0, "108", "111", "105", "109"),
                candle(1, "110", "112", "95", "98")
        ), "98");

        var levels = levels(
                List.of(priceLevel(
                        SupportResistanceService.LevelType.SUPPORT,
                        "100"
                )),
                List.of()
        );

        var result = service.analyze(context, levels);

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());
        assertEquals(
                "BEARISH_STRUCTURAL_SHIFT_CONFIRMED_BY_SUPPORT_BREAK",
                result.reason()
        );
        assertEquals(new BigDecimal("100"), result.referenceLevel());

        assertConfirmedMetadata(result, "BEARISH", BASE.plusMinutes(1));
    }

    @Test
    void bullishShiftMustCloseAboveEntireResistanceZone() {

        var context = context(List.of(
                candle(0, "199", "201", "198", "200"),
                candle(1, "200", "203", "199", "202")
        ), "202");

        var resistance = new SupportResistanceService.PriceLevel(
                SupportResistanceService.LevelType.RESISTANCE,
                bd("200"),
                bd("205"),
                bd("202.5"),
                3
        );

        var result = service.analyze(
                context,
                levels(List.of(), List.of(resistance))
        );

        assertFalse(result.detected());
        assertEquals(
                "NO_CONFIRMED_SUPPORT_RESISTANCE_BREAK",
                result.reason()
        );

        assertUndetectedMetadata(result);
    }

    @Test
    void confirmsBullishShiftAboveUpperResistanceBoundary() {

        var context = context(List.of(
                candle(0, "200", "204", "199", "202"),
                candle(1, "202", "208", "201", "206")
        ), "206");

        var resistance = new SupportResistanceService.PriceLevel(
                SupportResistanceService.LevelType.RESISTANCE,
                bd("200"),
                bd("205"),
                bd("202.5"),
                3
        );

        var result = service.analyze(
                context,
                levels(List.of(), List.of(resistance))
        );

        assertTrue(result.detected());
        assertEquals("BULLISH", result.direction());
        assertEquals(bd("205"), result.referenceLevel());

        assertConfirmedMetadata(result, "BULLISH", BASE.plusMinutes(1));
    }

    @Test
    void confirmsBearishShiftBelowLowerSupportBoundary() {

        var context = context(List.of(
                candle(0, "103", "105", "100", "102"),
                candle(1, "102", "103", "95", "98")
        ), "98");

        var support = new SupportResistanceService.PriceLevel(
                SupportResistanceService.LevelType.SUPPORT,
                bd("100"),
                bd("105"),
                bd("102.5"),
                3
        );

        var result = service.analyze(
                context,
                levels(List.of(support), List.of())
        );

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());
        assertEquals(bd("100"), result.referenceLevel());

        assertConfirmedMetadata(result, "BEARISH", BASE.plusMinutes(1));
    }

    @Test
    void laterCloseBackAcrossBrokenLevelInvalidatesShift() {

        var context = context(List.of(
                candle(0, "195", "198", "190", "194"),
                candle(1, "190", "205", "188", "202"),
                candle(2, "202", "204", "190", "195")
        ), "195");

        var levels = levels(
                List.of(),
                List.of(priceLevel(
                        SupportResistanceService.LevelType.RESISTANCE,
                        "200"
                ))
        );

        var result = service.analyze(context, levels);

        assertFalse(result.detected());
        assertEquals(
                "NO_CONFIRMED_SUPPORT_RESISTANCE_BREAK",
                result.reason()
        );
        assertEquals(bd("0"), result.confidenceScore());

        assertUndetectedMetadata(result);
    }

    @Test
    void laterCloseBackAboveBrokenSupportInvalidatesBearishShift() {

        var context = context(List.of(
                candle(0, "108", "111", "105", "109"),
                candle(1, "110", "112", "95", "98"),
                candle(2, "98", "105", "96", "102")
        ), "102");

        var levels = levels(
                List.of(priceLevel(
                        SupportResistanceService.LevelType.SUPPORT,
                        "100"
                )),
                List.of()
        );

        var result = service.analyze(context, levels);

        assertFalse(result.detected());
        assertEquals(
                "NO_CONFIRMED_SUPPORT_RESISTANCE_BREAK",
                result.reason()
        );

        assertUndetectedMetadata(result);
    }

    @Test
    void selectsNewestSurvivingShiftCandidate() {

        var context = context(List.of(
                candle(0, "60", "65", "55", "60"),
                candle(1, "60", "95", "59", "90"),
                candle(2, "90", "92", "65", "70")
        ), "70");

        var resistance = priceLevel(
                SupportResistanceService.LevelType.RESISTANCE,
                "50"
        );

        var support = priceLevel(
                SupportResistanceService.LevelType.SUPPORT,
                "80"
        );

        var result = service.analyze(
                context,
                levels(List.of(support), List.of(resistance))
        );

        assertTrue(result.detected());
        assertEquals("BEARISH", result.direction());
        assertEquals(bd("80"), result.referenceLevel());

        assertConfirmedMetadata(result, "BEARISH", BASE.plusMinutes(2));
    }

    @Test
    void rejectsInvalidResistanceLevel() {

        var context = context(List.of(
                candle(0, "195", "198", "190", "194"),
                candle(1, "190", "205", "188", "202")
        ), "202");

        var invalidResistance = new SupportResistanceService.PriceLevel(
                SupportResistanceService.LevelType.RESISTANCE,
                bd("205"),
                bd("200"),
                bd("202"),
                3
        );

        var result = service.analyze(
                context,
                levels(List.of(), List.of(invalidResistance))
        );

        assertFalse(result.detected());
        assertEquals(
                "NO_VALID_SUPPORT_OR_RESISTANCE_LEVELS",
                result.reason()
        );

        assertUndetectedMetadata(result);
    }

    @Test
    void rejectsResistancePlacedInSupportLevels() {

        var context = context(List.of(
                candle(0, "195", "198", "190", "194"),
                candle(1, "190", "205", "188", "202")
        ), "202");

        var wrongType = priceLevel(
                SupportResistanceService.LevelType.RESISTANCE,
                "200"
        );

        var result = service.analyze(
                context,
                levels(List.of(wrongType), List.of())
        );

        assertFalse(result.detected());
        assertEquals(
                "NO_VALID_SUPPORT_OR_RESISTANCE_LEVELS",
                result.reason()
        );

        assertUndetectedMetadata(result);
    }

    @Test
    void rejectsSupportResistanceDataForDifferentSymbol() {

        var context = context(List.of(
                candle(0, "195", "198", "190", "194"),
                candle(1, "190", "205", "188", "202")
        ), "202");

        var mismatchedLevels =
                new SupportResistanceService.SupportResistanceResult(
                        "EUR/USD",
                        "15M",
                        List.of(),
                        List.of(priceLevel(
                                SupportResistanceService.LevelType.RESISTANCE,
                                "200"
                        )),
                        null, null, null, null,
                        2, bd("200"), BASE.plusMinutes(1), BASE
                );

        var result = service.analyze(context, mismatchedLevels);

        assertFalse(result.detected());
        assertEquals(
                "SUPPORT_RESISTANCE_CONTEXT_MISMATCH",
                result.reason()
        );

        assertUndetectedMetadata(result);
    }

    @Test
    void rejectsSupportResistanceDataForDifferentTimeframe() {

        var context = context(List.of(
                candle(0, "195", "198", "190", "194"),
                candle(1, "190", "205", "188", "202")
        ), "202");

        var mismatchedLevels =
                new SupportResistanceService.SupportResistanceResult(
                        "XAU/USD",
                        "1H",
                        List.of(),
                        List.of(priceLevel(
                                SupportResistanceService.LevelType.RESISTANCE,
                                "200"
                        )),
                        null, null, null, null,
                        2, bd("200"), BASE.plusMinutes(1), BASE
                );

        var result = service.analyze(context, mismatchedLevels);

        assertFalse(result.detected());
        assertEquals(
                "SUPPORT_RESISTANCE_CONTEXT_MISMATCH",
                result.reason()
        );

        assertUndetectedMetadata(result);
    }

    @Test
    void ignoresInvalidOhlcCandles() {

        var invalidCandle = candle(
                1, "190", "180", "188", "202"
        );

        var context = context(List.of(
                candle(0, "195", "198", "190", "194"),
                invalidCandle
        ), "202");

        var result = service.analyze(
                context,
                levels(
                        List.of(),
                        List.of(priceLevel(
                                SupportResistanceService.LevelType.RESISTANCE,
                                "200"
                        ))
                )
        );

        assertFalse(result.detected());
        assertEquals(
                "INSUFFICIENT_VALID_CANDLES",
                result.reason()
        );

        assertUndetectedMetadata(result);
    }

    @Test
    void missingSupportAndResistanceLevelsCannotConfirmShift() {

        var context = context(List.of(
                candle(0, "195", "198", "190", "194"),
                candle(1, "190", "205", "188", "202")
        ), "202");

        var result = service.analyze(
                context,
                levels(List.of(), List.of())
        );

        assertFalse(result.detected());
        assertEquals(
                "NO_VALID_SUPPORT_OR_RESISTANCE_LEVELS",
                result.reason()
        );

        assertUndetectedMetadata(result);
    }

    @Test
    void nullSupportResistanceDataCannotConfirmShift() {

        var context = context(List.of(
                candle(0, "195", "198", "190", "194"),
                candle(1, "190", "205", "188", "202")
        ), "202");

        var result = service.analyze(context, null);

        assertFalse(result.detected());
        assertEquals(
                "SUPPORT_RESISTANCE_DATA_UNAVAILABLE",
                result.reason()
        );

        assertUndetectedMetadata(result);
    }

    @Test
    void rejectsNullAnalysisContext() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.analyze(
                        (MarketTrendService.MarketAnalysisContext) null
                )
        );
    }

    private void assertConfirmedMetadata(
            ShiftDetectionService.ShiftResult result,
            String expectedDirection,
            OffsetDateTime expectedConfirmationTime) {

        assertEquals(STRATEGY_ID, result.strategyId());
        assertEquals(STRATEGY_NAME, result.strategyName());
        assertEquals(expectedDirection, result.direction());
        assertEquals(expectedConfirmationTime, result.confirmationTime());
        assertEquals(new BigDecimal("50.00"), result.confidenceScore());
        assertNotNull(result.analyzedAt());
    }

    private void assertUndetectedMetadata(
            ShiftDetectionService.ShiftResult result) {

        assertEquals(STRATEGY_ID, result.strategyId());
        assertEquals(STRATEGY_NAME, result.strategyName());
        assertNull(result.confirmationTime());
        assertEquals(BigDecimal.ZERO, result.confidenceScore());
        assertNotNull(result.analyzedAt());
    }

    private MarketTrendService.MarketAnalysisContext context(
            List<MarketPrice> candles,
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
                List.of(),
                new BigDecimal(latestClose),
                latest,
                candles.size(),
                BASE
        );

        return new MarketTrendService.MarketAnalysisContext(
                trend,
                candles,
                List.of()
        );
    }

    private SupportResistanceService.SupportResistanceResult levels(
            List<SupportResistanceService.PriceLevel> supports,
            List<SupportResistanceService.PriceLevel> resistances) {

        return new SupportResistanceService.SupportResistanceResult(
                "XAU/USD",
                "15M",
                supports,
                resistances,
                null, null, null, null,
                2,
                BigDecimal.ZERO,
                BASE.plusMinutes(1),
                BASE
        );
    }

    private SupportResistanceService.PriceLevel priceLevel(
            SupportResistanceService.LevelType type,
            String price) {

        BigDecimal value = new BigDecimal(price);

        return new SupportResistanceService.PriceLevel(
                type,
                value,
                value,
                value,
                2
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
        candle.setTimeframe("15M");
        candle.setOpen(bd(open));
        candle.setHigh(bd(high));
        candle.setLow(bd(low));
        candle.setClose(bd(close));

        return candle;
    }

    private BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
