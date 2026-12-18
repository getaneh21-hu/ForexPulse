
package com.getaneh.forexpulse.analysis;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

class ForexPulseForecastingEngineTest {

    private ForexPulseForecastingEngine engine;
    private Method evaluateStrategy2;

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
                        PullbackAnalysisService.PullbackResult.class,
                        FlipDetectionService.FlipResult.class,
                        ShiftDetectionService.ShiftResult.class,
                        FakeoutDetectionService.FakeoutResult.class
                );

        evaluateStrategy2.setAccessible(true);
    }

    private ForexPulseForecastingEngine.Strategy2Decision evaluate(
            PullbackAnalysisService.PullbackResult pullback,
            FlipDetectionService.FlipResult flip,
            ShiftDetectionService.ShiftResult shift,
            FakeoutDetectionService.FakeoutResult fakeout)
            throws Exception {

        return (ForexPulseForecastingEngine.Strategy2Decision)
                evaluateStrategy2.invoke(
                        engine, pullback, flip, shift, fakeout
                );
    }

    private PullbackAnalysisService.PullbackResult pullback(
            boolean detected, String direction, String reason) {

        return new PullbackAnalysisService.PullbackResult(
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

    private FlipDetectionService.FlipResult flip(
            boolean detected, String direction, String reason) {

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
            boolean detected, String direction, String reason) {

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
            boolean detected, String direction, String reason) {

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

    private static final String CONFIRMED_PULLBACK_UP =
            "CONFIRMED_BULLISH_PULLBACK";

    private static final String CONFIRMED_PULLBACK_DOWN =
            "CONFIRMED_BEARISH_PULLBACK";

    private static final String CONFIRMED_FLIP =
            "ROLE_REVERSAL_CONFIRMED_AND_LATEST_CLOSE_HOLDS_FLIPPED_LEVEL";

    private static final String CONFIRMED_SHIFT =
            "STRUCTURAL_SHIFT_CONFIRMED_AFTER_OPPOSITE_LIQUIDITY_SWEEP_AND_SWING_BREAK";

    private static final String CONFIRMED_FAKEOUT_UP =
            "BULLISH_FAKEOUT_CONFIRMED_AFTER_SELL_SIDE_SWEEP_AND_RECLAIM";

    private static final String CONFIRMED_FAKEOUT_DOWN =
            "BEARISH_FAKEOUT_CONFIRMED_AFTER_BUY_SIDE_SWEEP_AND_RECLAIM";

    @Test
    void noEvidenceShouldReturnWaiting() throws Exception {

        var result = evaluate(null, null, null, null);

        assertEquals("WAITING", result.status());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(0, result.confirmedEvidence().size());
    }

    @Test
    void potentialPullbackShouldNotCountAsEvidence() throws Exception {

        var result = evaluate(
                pullback(true, "BULLISH", "POTENTIAL_BULLISH_PULLBACK"),
                null, null, null
        );

        assertEquals("WAITING", result.status());
    }

    @Test
    void unconfirmedFlipShouldNotCountAsEvidence() throws Exception {

        var result = evaluate(
                null,
                flip(true, "BULLISH",
                        "ROLE_REVERSAL_DETECTED_BUT_LATEST_CLOSE_DID_NOT_HOLD_FLIPPED_LEVEL"),
                null,
                null
        );

        assertEquals("WAITING", result.status());
    }

    @Test
    void unconfirmedShiftShouldNotCountAsEvidence() throws Exception {

        var result = evaluate(
                null, null,
                shift(true, "BEARISH",
                        "OPPOSITE_SWEEP_WITHOUT_POST_SWEEP_STRUCTURAL_BREAK"),
                null
        );

        assertEquals("WAITING", result.status());
    }

    @Test
    void unconfirmedFakeoutShouldNotCountAsEvidence() throws Exception {

        var result = evaluate(
                null, null, null,
                fakeout(true, "BULLISH",
                        "SWEEP_DETECTED_BUT_CANDLE_DID_NOT_CLOSE_BACK_INSIDE_LEVEL")
        );

        assertEquals("WAITING", result.status());
    }

    @Test
    void confirmedBullishPullbackShouldBeProvisional() throws Exception {

        var result = evaluate(
                pullback(true, "BULLISH", CONFIRMED_PULLBACK_UP),
                null, null, null
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("UP", result.direction());
    }

    @Test
    void confirmedBearishFlipShouldBeProvisional() throws Exception {

        var result = evaluate(
                null,
                flip(true, "BEARISH", CONFIRMED_FLIP),
                null,
                null
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("DOWN", result.direction());
    }

    @Test
    void confirmedShiftShouldBeProvisional() throws Exception {

        var result = evaluate(
                null, null,
                shift(true, "BEARISH", CONFIRMED_SHIFT),
                null
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("DOWN", result.direction());
    }

    @Test
    void confirmedFakeoutShouldBeProvisional() throws Exception {

        var result = evaluate(
                null, null, null,
                fakeout(true, "BULLISH", CONFIRMED_FAKEOUT_UP)
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("UP", result.direction());
    }

    @Test
    void twoIndependentConfirmedSignalsShouldConfirmDirection()
            throws Exception {

        var result = evaluate(
                pullback(true, "BULLISH", CONFIRMED_PULLBACK_UP),
                flip(true, "BULLISH", CONFIRMED_FLIP),
                null,
                null
        );

        assertEquals("CONFIRMED", result.status());
        assertEquals("UP", result.direction());
        assertEquals(2, result.confirmedEvidence().size());
    }

    @Test
    void shiftAndFakeoutInSameDirectionShouldCountAsOneEvidence()
            throws Exception {

        var result = evaluate(
                null,
                null,
                shift(true, "BULLISH", CONFIRMED_SHIFT),
                fakeout(true, "BULLISH", CONFIRMED_FAKEOUT_UP)
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("UP", result.direction());
        assertEquals(1, result.confirmedEvidence().size());
    }

    @Test
    void oppositeConfirmedSignalsShouldReturnMixed() throws Exception {

        var result = evaluate(
                pullback(true, "BULLISH", CONFIRMED_PULLBACK_UP),
                flip(true, "BEARISH", CONFIRMED_FLIP),
                null,
                null
        );

        assertEquals("MIXED", result.status());
        assertEquals("MIXED", result.direction());
    }

    @Test
    void oppositeConfirmedShiftAndFakeoutShouldReturnMixed()
            throws Exception {

        var result = evaluate(
                null,
                null,
                shift(true, "BULLISH", CONFIRMED_SHIFT),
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
                null,
                shift(true, "BULLISH", CONFIRMED_SHIFT),
                fakeout(true, "BEARISH",
                        "FAKEOUT_RECLAIM_INVALIDATED_BY_LATER_CANDLE_CLOSE")
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("UP", result.direction());
        assertEquals(1, result.confirmedEvidence().size());
    }

    @Test
    void detectedButUnconfirmedFlipMustNotConfirmWithPullback()
            throws Exception {

        var result = evaluate(
                pullback(true, "BULLISH", CONFIRMED_PULLBACK_UP),
                flip(true, "BULLISH",
                        "ROLE_REVERSAL_DETECTED_BUT_LATEST_CLOSE_DID_NOT_HOLD_FLIPPED_LEVEL"),
                null,
                null
        );

        assertEquals("PROVISIONAL", result.status());
        assertEquals("UP", result.direction());
        assertEquals(1, result.confirmedEvidence().size());
    }
}
