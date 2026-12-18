
package com.getaneh.forexpulse.analysis;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class ForexPulseForecastingEngine {

    private static final Set<String> SUPPORTED_TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

    private static final int MINIMUM_CONFIRMED_EVIDENCE = 2;

    private static final String CONFIRMED_BULLISH_PULLBACK =
            "CONFIRMED_BULLISH_PULLBACK";

    private static final String CONFIRMED_BEARISH_PULLBACK =
            "CONFIRMED_BEARISH_PULLBACK";

    private static final String CONFIRMED_FLIP =
            "ROLE_REVERSAL_CONFIRMED_AND_LATEST_CLOSE_HOLDS_FLIPPED_LEVEL";

    private static final String CONFIRMED_SHIFT =
            "STRUCTURAL_SHIFT_CONFIRMED_AFTER_OPPOSITE_LIQUIDITY_SWEEP_AND_SWING_BREAK";

    private static final String CONFIRMED_BULLISH_FAKEOUT =
            "BULLISH_FAKEOUT_CONFIRMED_AFTER_SELL_SIDE_SWEEP_AND_RECLAIM";

    private static final String CONFIRMED_BEARISH_FAKEOUT =
            "BEARISH_FAKEOUT_CONFIRMED_AFTER_BUY_SIDE_SWEEP_AND_RECLAIM";

    private final MarketTrendService marketTrendService;
    private final SupportResistanceService supportResistanceService;
    private final LiquidityAnalysisService liquidityAnalysisService;
    private final PullbackAnalysisService pullbackAnalysisService;
    private final FlipDetectionService flipDetectionService;
    private final ShiftDetectionService shiftDetectionService;
    private final FakeoutDetectionService fakeoutDetectionService;

    public ForexPulseForecastingEngine(
            MarketTrendService marketTrendService,
            SupportResistanceService supportResistanceService,
            LiquidityAnalysisService liquidityAnalysisService,
            PullbackAnalysisService pullbackAnalysisService,
            FlipDetectionService flipDetectionService,
            ShiftDetectionService shiftDetectionService,
            FakeoutDetectionService fakeoutDetectionService) {

        this.marketTrendService = marketTrendService;
        this.supportResistanceService = supportResistanceService;
        this.liquidityAnalysisService = liquidityAnalysisService;
        this.pullbackAnalysisService = pullbackAnalysisService;
        this.flipDetectionService = flipDetectionService;
        this.shiftDetectionService = shiftDetectionService;
        this.fakeoutDetectionService = fakeoutDetectionService;
    }

    /**
     * SHORT_TERM = 15M + 4H
     * LONG_TERM  = 1H + 1D
     *
     * Strategy 2 independently determines direction.
     */
    public MultiTimeframeForecast analyze(String symbol) {

        String normalizedSymbol = normalizeSymbol(symbol);

        TimeframeForecast fifteenMinute =
                analyzeTimeframe(normalizedSymbol, "15M");

        TimeframeForecast fourHour =
                analyzeTimeframe(normalizedSymbol, "4H");

        TimeframeForecast oneHour =
                analyzeTimeframe(normalizedSymbol, "1H");

        TimeframeForecast oneDay =
                analyzeTimeframe(normalizedSymbol, "1D");

        ForecastPair shortTerm = combine(
                "SHORT_TERM",
                fifteenMinute,
                fourHour
        );

        ForecastPair longTerm = combine(
                "LONG_TERM",
                oneHour,
                oneDay
        );

        return new MultiTimeframeForecast(
                normalizedSymbol,
                shortTerm,
                longTerm,
                OffsetDateTime.now()
        );
    }

    /**
     * Performs one complete analysis per timeframe.
     *
     * Strategy 2 independently evaluates:
     * - Confirmed pullback
     * - Confirmed support/resistance flip
     * - Confirmed liquidity shift
     * - Confirmed fakeout
     *
     * Shift and fakeout share one liquidity-event evidence category.
     * Strategy 1 market trend is informational context only.
     */
    public TimeframeForecast analyzeTimeframe(
            String symbol,
            String timeframe) {

        String normalizedSymbol = normalizeSymbol(symbol);
        String normalizedTimeframe = normalizeTimeframe(timeframe);

        MarketTrendService.MarketAnalysisContext context =
                marketTrendService.analyzeContext(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        if (context == null || context.trend() == null) {
            throw new IllegalStateException(
                    "Market analysis could not produce a trend for "
                            + normalizedSymbol + " " + normalizedTimeframe
            );
        }

        MarketTrendService.TrendResult trend = context.trend();

        SupportResistanceService.SupportResistanceResult supportResistance =
                supportResistanceService.analyze(context);

        SupportResistanceService.RoleReversalResult roleReversals =
                supportResistance == null
                        ? null
                        : supportResistanceService.analyzeRoleReversals(
                                context,
                                supportResistance
                        );

        LiquidityAnalysisService.LiquidityResult liquidity =
                liquidityAnalysisService.analyze(context);

        PullbackAnalysisService.PullbackResult pullback =
                pullbackAnalysisService.analyze(
                        context,
                        supportResistance
                );

        FlipDetectionService.FlipResult flip =
                flipDetectionService.analyze(
                        context,
                        supportResistance,
                        roleReversals
                );

        ShiftDetectionService.ShiftResult shift =
                shiftDetectionService.analyze(
                        context,
                        liquidity
                );

        FakeoutDetectionService.FakeoutResult fakeout =
                fakeoutDetectionService.analyze(
                        context,
                        liquidity
                );

        Strategy2Decision strategy2Decision = evaluateStrategy2(
                pullback,
                flip,
                shift,
                fakeout
        );

        return new TimeframeForecast(
                normalizedSymbol,
                normalizedTimeframe,
                strategy2Decision.direction(),
                trend,
                supportResistance,
                liquidity,
                pullback,
                flip,
                shift,
                fakeout,
                strategy2Decision,
                OffsetDateTime.now()
        );
    }

    /**
     * Evaluates only genuinely confirmed Strategy 2 evidence.
     *
     * Pullback and flip are independent evidence categories.
     * Shift and fakeout share one liquidity-event category.
     */
    private Strategy2Decision evaluateStrategy2(
            PullbackAnalysisService.PullbackResult pullback,
            FlipDetectionService.FlipResult flip,
            ShiftDetectionService.ShiftResult shift,
            FakeoutDetectionService.FakeoutResult fakeout) {

        List<String> bullishEvidence = new ArrayList<>();
        List<String> bearishEvidence = new ArrayList<>();

        // 1. Confirmed pullback only.
        if (isConfirmedPullback(pullback)) {

            addEvidence(
                    pullback.direction(),
                    "CONFIRMED_PULLBACK",
                    bullishEvidence,
                    bearishEvidence
            );
        }

        // 2. Confirmed support/resistance flip only.
        if (isConfirmedFlip(flip)) {

            addEvidence(
                    flip.direction(),
                    "CONFIRMED_FLIP",
                    bullishEvidence,
                    bearishEvidence
            );
        }

        // 3. Confirmed liquidity-event evidence.
        addLiquidityEventEvidence(
                shift,
                fakeout,
                bullishEvidence,
                bearishEvidence
        );

        boolean hasBullishEvidence = !bullishEvidence.isEmpty();
        boolean hasBearishEvidence = !bearishEvidence.isEmpty();

        List<String> evidence = new ArrayList<>();
        evidence.addAll(bullishEvidence);
        evidence.addAll(bearishEvidence);

        // No confirmed evidence.
        if (!hasBullishEvidence && !hasBearishEvidence) {

            return new Strategy2Decision(
                    "WAITING",
                    "NEUTRAL",
                    false,
                    evidence,
                    "NO_CONFIRMED_STRATEGY_2_EVIDENCE"
            );
        }

        // Confirmed opposing evidence.
        if (hasBullishEvidence && hasBearishEvidence) {

            return new Strategy2Decision(
                    "MIXED",
                    "MIXED",
                    false,
                    evidence,
                    "STRATEGY_2_HAS_BULLISH_AND_BEARISH_EVIDENCE"
            );
        }

        String direction = hasBullishEvidence ? "UP" : "DOWN";

        List<String> directionalEvidence =
                hasBullishEvidence
                        ? bullishEvidence
                        : bearishEvidence;

        // One independent confirmed category.
        if (directionalEvidence.size()
                < MINIMUM_CONFIRMED_EVIDENCE) {

            return new Strategy2Decision(
                    "PROVISIONAL",
                    direction,
                    false,
                    evidence,
                    "ONE_CONFIRMED_EVIDENCE_TYPE_STRATEGY_2_DIRECTION_PROVISIONAL"
            );
        }

        // Two or more independent confirmed categories agree.
        return new Strategy2Decision(
                "CONFIRMED",
                direction,
                false,
                evidence,
                "MULTIPLE_CONFIRMED_STRATEGY_2_EVIDENCE_TYPES_AGREE"
        );
    }

    /**
     * A pullback is confirmed only when:
     * - detected is true
     * - reason exactly matches a confirmed pullback result
     */
    private boolean isConfirmedPullback(
            PullbackAnalysisService.PullbackResult pullback) {

        if (pullback == null || !pullback.detected()) {
            return false;
        }

        return CONFIRMED_BULLISH_PULLBACK.equals(pullback.reason())
                || CONFIRMED_BEARISH_PULLBACK.equals(pullback.reason());
    }

    /**
     * A flip is confirmed only when:
     * - detected is true
     * - the role reversal is confirmed
     * - the latest close holds the flipped level
     */
    private boolean isConfirmedFlip(
            FlipDetectionService.FlipResult flip) {

        return flip != null
                && flip.detected()
                && CONFIRMED_FLIP.equals(flip.reason());
    }

    /**
     * A shift is confirmed only after:
     * - an opposite liquidity sweep
     * - reclaim of the swept level
     * - a confirmed structural break
     */
    private boolean isConfirmedShift(
            ShiftDetectionService.ShiftResult shift) {

        return shift != null
                && shift.detected()
                && CONFIRMED_SHIFT.equals(shift.reason());
    }

    /**
     * A fakeout is confirmed only after:
     * - a genuine liquidity sweep
     * - reclaim of the swept level
     * - no invalidating later candle close
     */
    private boolean isConfirmedFakeout(
            FakeoutDetectionService.FakeoutResult fakeout) {

        if (fakeout == null || !fakeout.detected()) {
            return false;
        }

        return CONFIRMED_BULLISH_FAKEOUT.equals(fakeout.reason())
                || CONFIRMED_BEARISH_FAKEOUT.equals(fakeout.reason());
    }

    /**
     * Shift and fakeout may describe the same liquidity event.
     *
     * When they agree, they count as ONE evidence category.
     * When only one is confirmed, only that result counts.
     * When both are confirmed but disagree, both directions
     * are retained and Strategy 2 returns MIXED.
     */
    private void addLiquidityEventEvidence(
            ShiftDetectionService.ShiftResult shift,
            FakeoutDetectionService.FakeoutResult fakeout,
            List<String> bullishEvidence,
            List<String> bearishEvidence) {

        boolean confirmedShift = isConfirmedShift(shift);
        boolean confirmedFakeout = isConfirmedFakeout(fakeout);

        if (!confirmedShift && !confirmedFakeout) {
            return;
        }

        String shiftDirection = confirmedShift
                ? normalizeEvidenceDirection(shift.direction())
                : null;

        String fakeoutDirection = confirmedFakeout
                ? normalizeEvidenceDirection(fakeout.direction())
                : null;

        if (shiftDirection == null && fakeoutDirection == null) {
            return;
        }

        // Both confirmed, but their directions disagree.
        if (shiftDirection != null
                && fakeoutDirection != null
                && !shiftDirection.equals(fakeoutDirection)) {

            addEvidence(
                    shiftDirection,
                    "CONFIRMED_SHIFT",
                    bullishEvidence,
                    bearishEvidence
            );

            addEvidence(
                    fakeoutDirection,
                    "CONFIRMED_FAKEOUT",
                    bullishEvidence,
                    bearishEvidence
            );

            return;
        }

        String direction = shiftDirection != null
                ? shiftDirection
                : fakeoutDirection;

        String evidenceName;

        if (shiftDirection != null && fakeoutDirection != null) {

            evidenceName =
                    "CONFIRMED_LIQUIDITY_EVENT_SHIFT_AND_FAKEOUT";

        } else if (shiftDirection != null) {

            evidenceName = "CONFIRMED_SHIFT";

        } else {

            evidenceName = "CONFIRMED_FAKEOUT";
        }

        addEvidence(
                direction,
                evidenceName,
                bullishEvidence,
                bearishEvidence
        );
    }

    /**
     * Converts supported evidence directions into UP or DOWN.
     */
    private String normalizeEvidenceDirection(String direction) {

        if (direction == null || direction.isBlank()) {
            return null;
        }

        return switch (direction.trim().toUpperCase(Locale.ROOT)) {
            case "BULLISH", "UP" -> "UP";
            case "BEARISH", "DOWN" -> "DOWN";
            default -> null;
        };
    }

    /**
     * Adds evidence to the correct directional collection.
     */
    private void addEvidence(
            String direction,
            String evidenceName,
            List<String> bullishEvidence,
            List<String> bearishEvidence) {

        String normalizedDirection =
                normalizeEvidenceDirection(direction);

        if ("UP".equals(normalizedDirection)) {

            addUnique(bullishEvidence, evidenceName);

        } else if ("DOWN".equals(normalizedDirection)) {

            addUnique(bearishEvidence, evidenceName);
        }
    }

    private void addUnique(
            List<String> evidence,
            String evidenceName) {

        if (!evidence.contains(evidenceName)) {
            evidence.add(evidenceName);
        }
    }

    private String normalizeSymbol(String symbol) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required."
            );
        }

        return symbol.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeTimeframe(String timeframe) {

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Timeframe is required."
            );
        }

        String normalized =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!SUPPORTED_TIMEFRAMES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "Unsupported timeframe. Use 15M, 1H, 4H, or 1D."
            );
        }

        return normalized;
    }

    /**
     * BUY/SELL remains disabled until probability
     * is backed by a validated model.
     */
    private ForecastPair combine(
            String strategy,
            TimeframeForecast first,
            TimeframeForecast second) {

        boolean agreement =
                first.predictedDirection().equals(
                        second.predictedDirection()
                )
                && !"NEUTRAL".equals(first.predictedDirection())
                && !"MIXED".equals(first.predictedDirection());

        String direction = agreement
                ? first.predictedDirection()
                : "NEUTRAL";

        BigDecimal probability = null;
        boolean probabilityValidated = false;
        String signal = "WAIT";

        String reason = agreement
                ? "STRATEGY_2_TIMEFRAME_DIRECTIONS_AGREE_BUT_PROBABILITY_IS_NOT_VALIDATED"
                : "STRATEGY_2_TIMEFRAME_DIRECTIONS_DO_NOT_AGREE";

        return new ForecastPair(
                strategy,
                first,
                second,
                agreement,
                direction,
                probability,
                signal,
                probabilityValidated,
                reason
        );
    }

    public record Strategy2Decision(
            String status,
            String direction,
            boolean confirmsStrategy1,
            List<String> confirmedEvidence,
            String reason
    ) {}

    public record TimeframeForecast(
            String symbol,
            String timeframe,
            String predictedDirection,
            MarketTrendService.TrendResult marketTrend,
            SupportResistanceService.SupportResistanceResult supportResistance,
            LiquidityAnalysisService.LiquidityResult liquidity,
            PullbackAnalysisService.PullbackResult pullback,
            FlipDetectionService.FlipResult flip,
            ShiftDetectionService.ShiftResult shift,
            FakeoutDetectionService.FakeoutResult fakeout,
            Strategy2Decision strategy2Decision,
            OffsetDateTime generatedAt
    ) {}

    public record ForecastPair(
            String strategy,
            TimeframeForecast firstTimeframe,
            TimeframeForecast secondTimeframe,
            boolean directionAgreement,
            String predictedDirection,
            BigDecimal probability,
            String signal,
            boolean probabilityValidated,
            String reason
    ) {}

    public record MultiTimeframeForecast(
            String symbol,
            ForecastPair shortTerm,
            ForecastPair longTerm,
            OffsetDateTime generatedAt
    ) {}
}
