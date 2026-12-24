
package com.getaneh.forexpulse.analysis;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class ForexPulseForecastingEngineTest {

    private ForexPulseForecastingEngine engine;
    private MarketTrendService marketTrendService;

    private Method evaluateStrategy2;
    private Method combine;
    private Method unavailableTimeframe;

    private static final String FLIP =
            "ROLE_REVERSAL_CONFIRMED_AND_LATEST_CLOSE_HOLDS_FLIPPED_LEVEL";

    private static final String SHIFT_UP =
            "BULLISH_STRUCTURAL_SHIFT_CONFIRMED_BY_RESISTANCE_BREAK";

    private static final String SHIFT_DOWN =
            "BEARISH_STRUCTURAL_SHIFT_CONFIRMED_BY_SUPPORT_BREAK";

    private static final String FAKEOUT_UP =
            "BULLISH_FAKEOUT_CONFIRMED_AFTER_SELL_SIDE_SWEEP_AND_RECLAIM";

    private static final String FAKEOUT_DOWN =
            "BEARISH_FAKEOUT_CONFIRMED_AFTER_BUY_SIDE_SWEEP_AND_RECLAIM";

    private static final String FLIP_ID =
            "SUPPORT_RESISTANCE_ROLE_REVERSAL";

    private static final String FLIP_NAME =
            "ForexPulse Support and Resistance Role Reversal";

    private static final String SHIFT_ID =
            "SUPPORT_RESISTANCE_STRUCTURAL_SHIFT";

    private static final String SHIFT_NAME =
            "ForexPulse Support and Resistance Structural Shift";

    private static final String FAKEOUT_ID =
            "LIQUIDITY_SWEEP_RECLAIM";

    private static final String FAKEOUT_NAME =
            "ForexPulse Liquidity Sweep and Reclaim";

    @BeforeEach
    void setUp() throws Exception {

        marketTrendService = mock(MarketTrendService.class);

        engine = new ForexPulseForecastingEngine(
                marketTrendService,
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

        combine = ForexPulseForecastingEngine.class.getDeclaredMethod(
                "combine",
                String.class,
                ForexPulseForecastingEngine.TimeframeForecast.class,
                ForexPulseForecastingEngine.TimeframeForecast.class
        );

        combine.setAccessible(true);

        unavailableTimeframe =
                ForexPulseForecastingEngine.class.getDeclaredMethod(
                        "unavailableTimeframe",
                        String.class,
                        String.class,
                        String.class
                );

        unavailableTimeframe.setAccessible(true);
    }

    private ForexPulseForecastingEngine.Strategy2Decision evaluate(
            FlipDetectionService.FlipResult flip,
            ShiftDetectionService.ShiftResult shift,
            FakeoutDetectionService.FakeoutResult fakeout
    ) throws Exception {

        return (ForexPulseForecastingEngine.Strategy2Decision)
                evaluateStrategy2.invoke(engine, flip, shift, fakeout);
    }

    private FlipDetectionService.FlipResult flip(
            String direction,
            String reason,
            String confidence
    ) {

        return new FlipDetectionService.FlipResult(
                "XAU/USD",
                "15M",
                true,
                direction,
                reason,
                FLIP_ID,
                FLIP_NAME,
                null,
                BigDecimal.ONE,
                OffsetDateTime.now(),
                OffsetDateTime.now(),
                new BigDecimal(confidence)
        );
    }

    private ShiftDetectionService.ShiftResult shift(
            String direction,
            String reason,
            String confidence
    ) {

        return new ShiftDetectionService.ShiftResult(
                "XAU/USD",
                "15M",
                true,
                direction,
                reason,
                SHIFT_ID,
                SHIFT_NAME,
                BigDecimal.ONE,
                OffsetDateTime.now(),
                OffsetDateTime.now(),
                new BigDecimal(confidence)
        );
    }

    private FakeoutDetectionService.FakeoutResult fakeout(
            String direction,
            String reason,
            String confidence
    ) {

        return new FakeoutDetectionService.FakeoutResult(
                "XAU/USD",
                "15M",
                true,
                direction,
                reason,
                FAKEOUT_ID,
                FAKEOUT_NAME,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                OffsetDateTime.now(),
                OffsetDateTime.now(),
                new BigDecimal(confidence)
        );
    }

    private ForexPulseForecastingEngine.TimeframeForecast timeframe(
            String timeframe,
            String direction,
            String confidence
    ) {

        var decision = new ForexPulseForecastingEngine.Strategy2Decision(
                "CONFIRMED",
                direction,
                false,
                List.of("CONFIRMED_SHIFT"),
                "TEST",
                new BigDecimal(confidence)
        );

        return new ForexPulseForecastingEngine.TimeframeForecast(
                "XAU/USD",
                timeframe,
                direction,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                decision,
                OffsetDateTime.now()
        );
    }

    private ForexPulseForecastingEngine.TimeframeForecast unavailable(
            String timeframe
    ) throws Exception {

        return (ForexPulseForecastingEngine.TimeframeForecast)
                unavailableTimeframe.invoke(
                        engine,
                        "XAU/USD",
                        timeframe,
                        "TIMEFRAME_MARKET_DATA_UNAVAILABLE"
                );
    }

    private ForexPulseForecastingEngine.ForecastPair combineTimeframes(
            String strategy,
            ForexPulseForecastingEngine.TimeframeForecast first,
            ForexPulseForecastingEngine.TimeframeForecast second
    ) throws Exception {

        return (ForexPulseForecastingEngine.ForecastPair)
                combine.invoke(engine, strategy, first, second);
    }

    // ---------------------------------------------------------
    // Existing Strategy 2 tests
    // ---------------------------------------------------------

    @Test
    void noValidDetectorEvidenceProducesZero() throws Exception {

        var result = evaluate(null, null, null);

        assertEquals("WAITING", result.status());
        assertEquals("NEUTRAL", result.direction());
        assertEquals(BigDecimal.ZERO, result.confidencePercentage());
        assertTrue(result.contributingStrategies().isEmpty());
    }

    @Test
    void oneConfirmedDetectorStartsAtFiftyPercent() throws Exception {

        var result = evaluate(flip("BULLISH", FLIP, "50.00"), null, null);

        assertEquals("PROVISIONAL", result.status());
        assertEquals("UP", result.direction());
        assertEquals(new BigDecimal("50.00"), result.confidencePercentage());

        assertEquals(1, result.contributingStrategies().size());
        assertEquals(FLIP_ID,
                result.contributingStrategies().get(0).strategyId());
        assertEquals(FLIP_NAME,
                result.contributingStrategies().get(0).strategyName());
        assertEquals("BULLISH",
                result.contributingStrategies().get(0).direction());
    }

    @Test
    void engineSelectsHighestIndependentDetectorConfidenceWithoutAdding()
            throws Exception {

        var result = evaluate(
                flip("BEARISH", FLIP, "40.00"),
                shift("BEARISH", SHIFT_DOWN, "50.00"),
                null
        );

        assertEquals("DOWN", result.direction());
        assertEquals(new BigDecimal("50.00"), result.confidencePercentage());
        assertEquals(2, result.confirmedEvidence().size());
        assertEquals(2, result.contributingStrategies().size());
    }

    @Test
    void flipSeventyAndShiftFiftyRemainSeventy() throws Exception {

        var result = evaluate(
                flip("BULLISH", FLIP, "70.00"),
                shift("BULLISH", SHIFT_UP, "50.00"),
                null
        );

        assertEquals(new BigDecimal("70.00"), result.confidencePercentage());
        assertEquals(2, result.contributingStrategies().size());
    }

    @Test
    void higherFlipConfidenceWinsWithoutBoostFromShift() throws Exception {

        var result = evaluate(
                flip("BULLISH", FLIP, "89.00"),
                shift("BULLISH", SHIFT_UP, "50.00"),
                null
        );

        assertEquals(new BigDecimal("89.00"), result.confidencePercentage());
    }

    @Test
    void threeConfirmedDetectorsAtFiftyRemainFifty() throws Exception {

        var result = evaluate(
                flip("BEARISH", FLIP, "50.00"),
                shift("BEARISH", SHIFT_DOWN, "50.00"),
                fakeout("BEARISH", FAKEOUT_DOWN, "50.00")
        );

        assertEquals(new BigDecimal("50.00"), result.confidencePercentage());
        assertEquals(3, result.confirmedEvidence().size());
        assertEquals(3, result.contributingStrategies().size());
    }

    @Test
    void shiftEightyWinsOverFakeoutSeventy() throws Exception {

        var result = evaluate(
                null,
                shift("BEARISH", SHIFT_DOWN, "80.00"),
                fakeout("BEARISH", FAKEOUT_DOWN, "70.00")
        );

        assertEquals(new BigDecimal("80.00"), result.confidencePercentage());
        assertEquals(2, result.contributingStrategies().size());
    }

    @Test
    void conflictingConfirmedDetectorsProduceMixedZero() throws Exception {

        var result = evaluate(
                flip("BULLISH", FLIP, "80.00"),
                shift("BEARISH", SHIFT_DOWN, "70.00"),
                null
        );

        assertEquals("MIXED", result.status());
        assertEquals("MIXED", result.direction());
        assertEquals(BigDecimal.ZERO, result.confidencePercentage());
        assertTrue(result.contributingStrategies().isEmpty());
    }

    @Test
    void invalidDetectorReasonIsIgnored() throws Exception {

        var result = evaluate(
                flip("BULLISH", "ROLE_REVERSAL_NOT_CONFIRMED", "90.00"),
                shift("BULLISH", SHIFT_UP, "50.00"),
                null
        );

        assertEquals(new BigDecimal("50.00"), result.confidencePercentage());
        assertEquals(List.of("CONFIRMED_SHIFT"), result.confirmedEvidence());

        assertEquals(1, result.contributingStrategies().size());
        assertEquals(SHIFT_ID,
                result.contributingStrategies().get(0).strategyId());
    }

    // ---------------------------------------------------------
    // Existing timeframe combination tests
    // ---------------------------------------------------------

    @Test
    void agreeingUpDirectionsAtSeventyProduceBuy() throws Exception {

        var result = combineTimeframes(
                "SHORT_TERM",
                timeframe("15M", "UP", "80.00"),
                timeframe("4H", "UP", "70.00")
        );

        assertTrue(result.directionAgreement());
        assertEquals("UP", result.predictedDirection());
        assertEquals("BUY", result.signal());
        assertEquals(new BigDecimal("70.00"), result.confidencePercentage());
        assertNull(result.probability());
        assertFalse(result.probabilityValidated());
    }

    @Test
    void agreeingDownDirectionsAtSeventyProduceSell() throws Exception {

        var result = combineTimeframes(
                "LONG_TERM",
                timeframe("1H", "DOWN", "70.00"),
                timeframe("1D", "DOWN", "89.00")
        );

        assertTrue(result.directionAgreement());
        assertEquals("DOWN", result.predictedDirection());
        assertEquals("SELL", result.signal());
        assertEquals(new BigDecimal("70.00"), result.confidencePercentage());
    }

    @Test
    void agreeingDirectionsBelowSeventyProduceWait() throws Exception {

        var result = combineTimeframes(
                "SHORT_TERM",
                timeframe("15M", "UP", "69.99"),
                timeframe("4H", "UP", "80.00")
        );

        assertTrue(result.directionAgreement());
        assertEquals("UP", result.predictedDirection());
        assertEquals("WAIT", result.signal());
        assertEquals(new BigDecimal("69.99"), result.confidencePercentage());
    }

    @Test
    void conflictingTimeframeDirectionsProduceWait() throws Exception {

        var result = combineTimeframes(
                "SHORT_TERM",
                timeframe("15M", "UP", "89.00"),
                timeframe("4H", "DOWN", "80.00")
        );

        assertFalse(result.directionAgreement());
        assertEquals("NEUTRAL", result.predictedDirection());
        assertEquals("WAIT", result.signal());
        assertEquals(BigDecimal.ZERO, result.confidencePercentage());
    }

    @Test
    void neutralTimeframeDirectionProducesWait() throws Exception {

        var result = combineTimeframes(
                "LONG_TERM",
                timeframe("1H", "UP", "89.00"),
                timeframe("1D", "NEUTRAL", "80.00")
        );

        assertFalse(result.directionAgreement());
        assertEquals("WAIT", result.signal());
    }

    @Test
    void combinedConfidenceUsesTheWeakerTimeframe() throws Exception {

        var result = combineTimeframes(
                "SHORT_TERM",
                timeframe("15M", "DOWN", "89.00"),
                timeframe("4H", "DOWN", "80.00")
        );

        assertEquals(new BigDecimal("80.00"), result.confidencePercentage());
        assertEquals("SELL", result.signal());
    }

    // ---------------------------------------------------------
    // Independent timeframe availability tests
    // ---------------------------------------------------------

    @Test
    void unavailableTimeframeIsNotTreatedAsNeutral() throws Exception {

        var result = unavailable("15M");

        assertNotNull(result);
        assertFalse(result.available());
        assertEquals("15M", result.timeframe());
        assertEquals("UNAVAILABLE", result.predictedDirection());
        assertEquals("UNAVAILABLE", result.strategy2Decision().status());
        assertEquals("UNAVAILABLE", result.strategy2Decision().direction());
        assertEquals(
                "TIMEFRAME_MARKET_DATA_UNAVAILABLE",
                result.strategy2Decision().reason()
        );
        assertEquals(BigDecimal.ZERO, result.confidencePercentage());
    }

    @Test
    void unavailableFirstTimeframeMakesPairWait() throws Exception {

        var result = combineTimeframes(
                "SHORT_TERM",
                unavailable("15M"),
                timeframe("4H", "UP", "85.00")
        );

        assertFalse(result.directionAgreement());
        assertEquals("WAIT", result.signal());
        assertEquals("NEUTRAL", result.predictedDirection());
        assertEquals("TIMEFRAME_DATA_UNAVAILABLE", result.reason());
        assertEquals(BigDecimal.ZERO, result.confidencePercentage());
    }

    @Test
    void unavailableSecondTimeframeMakesPairWait() throws Exception {

        var result = combineTimeframes(
                "LONG_TERM",
                timeframe("1H", "UP", "85.00"),
                unavailable("1D")
        );

        assertFalse(result.directionAgreement());
        assertEquals("WAIT", result.signal());
        assertEquals("TIMEFRAME_DATA_UNAVAILABLE", result.reason());
        assertEquals(BigDecimal.ZERO, result.confidencePercentage());
    }

    @Test
    void unavailableShortTermDoesNotPreventLongTermBuy() throws Exception {

        var shortTerm = combineTimeframes(
                "SHORT_TERM",
                unavailable("15M"),
                timeframe("4H", "UP", "85.00")
        );

        var longTerm = combineTimeframes(
                "LONG_TERM",
                timeframe("1H", "UP", "80.00"),
                timeframe("1D", "UP", "75.00")
        );

        assertEquals("WAIT", shortTerm.signal());
        assertEquals("TIMEFRAME_DATA_UNAVAILABLE", shortTerm.reason());

        assertTrue(longTerm.directionAgreement());
        assertEquals("BUY", longTerm.signal());
        assertEquals(new BigDecimal("75.00"), longTerm.confidencePercentage());
    }

    @Test
    void unavailableShortTermDoesNotPreventLongTermSell() throws Exception {

        var shortTerm = combineTimeframes(
                "SHORT_TERM",
                timeframe("15M", "DOWN", "80.00"),
                unavailable("4H")
        );

        var longTerm = combineTimeframes(
                "LONG_TERM",
                timeframe("1H", "DOWN", "75.00"),
                timeframe("1D", "DOWN", "85.00")
        );

        assertEquals("WAIT", shortTerm.signal());

        assertTrue(longTerm.directionAgreement());
        assertEquals("SELL", longTerm.signal());
        assertEquals(new BigDecimal("75.00"), longTerm.confidencePercentage());
    }

    @Test
    void unavailableOneHourDoesNotMakeOneDayAvailableForecast() throws Exception {

        var result = combineTimeframes(
                "LONG_TERM",
                unavailable("1H"),
                timeframe("1D", "UP", "85.00")
        );

        assertFalse(result.directionAgreement());
        assertEquals("WAIT", result.signal());
        assertEquals("TIMEFRAME_DATA_UNAVAILABLE", result.reason());
    }

    @Test
    void unavailableOneDayDoesNotMakeOneHourAvailableForecast() throws Exception {

        var result = combineTimeframes(
                "LONG_TERM",
                timeframe("1H", "DOWN", "85.00"),
                unavailable("1D")
        );

        assertFalse(result.directionAgreement());
        assertEquals("WAIT", result.signal());
        assertEquals("TIMEFRAME_DATA_UNAVAILABLE", result.reason());
    }

    @Test
    void failureInOneMarketContextDoesNotStopOtherTimeframeAttempts()
            throws Exception {

        doAnswer(invocation -> {

            String timeframe = invocation.getArgument(1);

            if ("15M".equals(timeframe)) {
                throw new IllegalStateException(
                        "Stale candle rejected."
                );
            }

            return null;

        }).when(marketTrendService).analyzeContext(
                eq("XAU/USD"),
                anyString()
        );

        var result = engine.analyze("XAU/USD");

        assertNotNull(result);
        assertNotNull(result.shortTerm());
        assertNotNull(result.longTerm());

        verify(marketTrendService, times(1))
                .analyzeContext("XAU/USD", "15M");

        verify(marketTrendService, times(1))
                .analyzeContext("XAU/USD", "4H");

        verify(marketTrendService, times(1))
                .analyzeContext("XAU/USD", "1H");

        verify(marketTrendService, times(1))
                .analyzeContext("XAU/USD", "1D");

        assertEquals(
                "TIMEFRAME_DATA_UNAVAILABLE",
                result.shortTerm().reason()
        );

        assertEquals(
                "TIMEFRAME_DATA_UNAVAILABLE",
                result.longTerm().reason()
        );
    }
}
