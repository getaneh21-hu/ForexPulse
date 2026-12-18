
package com.getaneh.forexpulse.analysis;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

class ForexPulseForecastingEngineTest {

    private ForexPulseForecastingEngine engine;
    private Method evaluateStrategy2;

    private static final String CONFIRMED_FLIP =
            "ROLE_REVERSAL_CONFIRMED_AND_LATEST_CLOSE_HOLDS_FLIPPED_LEVEL";

    private static final String CONFIRMED_SHIFT =
            "STRUCTURAL_SHIFT_CONFIRMED_AFTER_OPPOSITE_LIQUIDITY_SWEEP_AND_SWING_BREAK";

    private static final String CONFIRMED_FAKEOUT_UP =
            "BULLISH_FAKEOUT_CONFIRMED_AFTER_SELL_SIDE_SWEEP_AND_RECLAIM";

    private static final String CONFIRMED_FAKEOUT_DOWN =
            "BEARISH_FAKEOUT_CONFIRMED_AFTER_BUY_SIDE_SWEEP_AND_RECLAIM";

    @BeforeEach
    void setUp() throws Exception {

        engine = new ForexPulseForecastingEngine(
                mock(MarketTrendService.class),
                mock(SupportResistanceService.class),
                mock(LiquidityAnalysisService.class),
                mock(PullbackAnalysisService.class),
                mock(FlipDetectionService.class),
                mock(ShiftDetectionService.class),
                mock(FakeoutDetectionService.class)
        );

        evaluateStrategy2 =
                ForexPulseForecastingEngine.class.getDeclaredMethod(
                        "evaluateStrategy2",
                        FlipDetectionService.FlipResult.class,
                        ShiftDetectionService.ShiftResult.class,
                        FakeoutDetectionService.FakeoutResult.class
                );

        evaluateStrategy2.setAccessible(true);
    }

    private ForexPulseForecastingEngine.Strategy2Decision evaluate(
            FlipDetectionService.FlipResult flip,
            ShiftDetectionService.ShiftResult shift,
            FakeoutDetectionService.FakeoutResult fakeout)
            throws Exception {

        return (ForexPulseForecastingEngine.Strategy2Decision)
                evaluateStrategy2.invoke(
                        engine,
                        flip,
                        shift,
                        fakeout
                );
    }

    private FlipDetectionService.FlipResult flip(
            boolean detected,
            String direction,
            String reason) {

        return new FlipDetectionService.FlipResult(
                "XAU/USD",
                "15M",
                detected,
                direction,
                reason,
                null,
                BigDecimal.ONE,
                OffsetDateTime.now()
        );
    }

    private ShiftDetectionService.ShiftResult shift(
            boolean detected,
            String direction,
            String reason) {

        return new ShiftDetectionService.ShiftResult(
                "XAU/USD",
                "15M",
                detected,
                direction,
                reason,
                BigDecimal.ONE,
                OffsetDateTime.now()
        );
    }

    private FakeoutDetectionService.FakeoutResult fakeout(
            boolean detected,
            String direction,
            String reason) {

        return new FakeoutDetectionService.FakeoutResult(
                "XAU/USD",
                "15M",
                detected,
                direction,
                reason,
                BigDecimal.ONE,
                OffsetDateTime.now()
        );
    }

    @Test
    void noEvidenceShouldReturnWaiting() throws Exception {

        var result = evaluate(null, null, null);

        assertEquals("WAITING", result.status());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(0, result.confirmedEvidence().size());
        assertEquals(
                new BigDecimal("0"),
                result.confidencePercentage()
        );
    }

    @Test
    void unconfirmedFlipShouldNotCountAsEvidence() throws Exception {

        var result = evaluate(
                flip(
                        true,
                        "BULLISH",
                        "ROLE_REVERSAL_DETECTED_BUT_LATEST_CLOSE_DID_NOT_HOLD_FLIPPED_LEVEL"
                ),
                null,
                null
        );

        assertEquals("WAITING", result.status());
        assertEquals("NEUTRAL", result.direction());
    }

    @Test
    void unconfirmedShiftShouldNotCountAsEvidence() throws Exception {

        var result = evaluate(
                null,
                shift(
                        true,
                        "BEARISH",
                        "OPPOSITE_SWEEP_WITHOUT_POST_SWEEP_STRUCTURAL_BREAK"
                ),
                null
        );

        assertEquals("WAITING", result.status());
    }

    @Test
    void unconfirmedFakeoutShouldNotCountAsEvidence() throws Exception {

        var result = evaluate(
                null,
                null,
                fakeout(
                        true,
                        "BULLISH",
                        "SWEEP_DETECTED_BUT_CANDLE_DID_NOT_CLOSE_BACK_INSIDE_LEVEL"
                )
        );

        assertEquals("WAITING", result.status());
    }

    @Test
    void confirmedBullishFlipAloneShouldBeProvisional()
            throws Exception {

        var result = evaluate(
                flip(true, "BULLISH", CONFIRMED_FLIP),
                null,
                null
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("UP", result.direction());
        assertEquals(1, result.confirmedEvidence().size());
        assertEquals(
                new BigDecimal("50.00"),
                result.confidencePercentage()
        );
    }

    @Test
    void confirmedBearishShiftAloneShouldBeProvisional()
            throws Exception {

        var result = evaluate(
                null,
                shift(true, "BEARISH", CONFIRMED_SHIFT),
                null
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("DOWN", result.direction());
        assertEquals(1, result.confirmedEvidence().size());
        assertEquals(
                new BigDecimal("50.00"),
                result.confidencePercentage()
        );
    }

    @Test
    void confirmedBullishFakeoutAloneShouldBeProvisional()
            throws Exception {

        var result = evaluate(
                null,
                null,
                fakeout(true, "BULLISH", CONFIRMED_FAKEOUT_UP)
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("UP", result.direction());
        assertEquals(1, result.confirmedEvidence().size());
        assertEquals(
                new BigDecimal("50.00"),
                result.confidencePercentage()
        );
    }

    @Test
    void confirmedBearishFakeoutAloneShouldBeProvisional()
            throws Exception {

        var result = evaluate(
                null,
                null,
                fakeout(true, "BEARISH", CONFIRMED_FAKEOUT_DOWN)
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("DOWN", result.direction());
    }

    @Test
    void flipAndFakeoutInSameDirectionShouldConfirm()
            throws Exception {

        var result = evaluate(
                flip(true, "BULLISH", CONFIRMED_FLIP),
                null,
                fakeout(true, "BULLISH", CONFIRMED_FAKEOUT_UP)
        );

        assertEquals("CONFIRMED", result.status());
        assertEquals("UP", result.direction());
        assertEquals(2, result.confirmedEvidence().size());
        assertEquals(
                new BigDecimal("70.00"),
                result.confidencePercentage()
        );
    }

    @Test
    void bearishFlipAndFakeoutInSameDirectionShouldConfirm()
            throws Exception {

        var result = evaluate(
                flip(true, "BEARISH", CONFIRMED_FLIP),
                null,
                fakeout(true, "BEARISH", CONFIRMED_FAKEOUT_DOWN)
        );

        assertEquals("CONFIRMED", result.status());
        assertEquals("DOWN", result.direction());
        assertEquals(2, result.confirmedEvidence().size());
    }

    @Test
    void shiftAndFakeoutInSameDirectionShouldCountAsOneEvidence()
            throws Exception {

        var result = evaluate(
                null,
                shift(true, "BULLISH", CONFIRMED_SHIFT),
                fakeout(true, "BULLISH", CONFIRMED_FAKEOUT_UP)
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("UP", result.direction());
        assertEquals(1, result.confirmedEvidence().size());
        assertEquals(
                new BigDecimal("50.00"),
                result.confidencePercentage()
        );
    }

    @Test
    void oppositeShiftAndFakeoutShouldReturnMixed()
            throws Exception {

        var result = evaluate(
                null,
                shift(true, "BULLISH", CONFIRMED_SHIFT),
                fakeout(true, "BEARISH", CONFIRMED_FAKEOUT_DOWN)
        );

        assertEquals("MIXED", result.status());
        assertEquals("MIXED", result.direction());
        assertEquals(
                BigDecimal.ZERO,
                result.confidencePercentage()
        );
    }

    @Test
    void oppositeFlipAndFakeoutShouldReturnMixed()
            throws Exception {

        var result = evaluate(
                flip(true, "BULLISH", CONFIRMED_FLIP),
                null,
                fakeout(true, "BEARISH", CONFIRMED_FAKEOUT_DOWN)
        );

        assertEquals("MIXED", result.status());
        assertEquals("MIXED", result.direction());
    }

    @Test
    void unconfirmedFakeoutMustNotConflictWithConfirmedShift()
            throws Exception {

        var result = evaluate(
                null,
                shift(true, "BULLISH", CONFIRMED_SHIFT),
                fakeout(
                        true,
                        "BEARISH",
                        "FAKEOUT_RECLAIM_INVALIDATED_BY_LATER_CANDLE_CLOSE"
                )
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("UP", result.direction());
        assertEquals(1, result.confirmedEvidence().size());
    }

    @Test
    void unconfirmedFlipMustNotConfirmWithFakeout()
            throws Exception {

        var result = evaluate(
                flip(
                        true,
                        "BULLISH",
                        "ROLE_REVERSAL_DETECTED_BUT_LATEST_CLOSE_DID_NOT_HOLD_FLIPPED_LEVEL"
                ),
                null,
                fakeout(true, "BULLISH", CONFIRMED_FAKEOUT_UP)
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("UP", result.direction());
        assertEquals(1, result.confirmedEvidence().size());
    }

    @Test
    void flipAndFakeoutWithDifferentDirectionsMustNotConfirm()
            throws Exception {

        var result = evaluate(
                flip(true, "BULLISH", CONFIRMED_FLIP),
                null,
                fakeout(true, "BEARISH", CONFIRMED_FAKEOUT_DOWN)
        );

        assertEquals("MIXED", result.status());
        assertEquals("MIXED", result.direction());
        assertEquals(2, result.confirmedEvidence().size());
    }
}
