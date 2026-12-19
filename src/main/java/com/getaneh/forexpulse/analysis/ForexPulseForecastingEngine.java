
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

    private static final BigDecimal NO_EVIDENCE_CONFIDENCE =
            BigDecimal.ZERO;

    private static final BigDecimal ONE_CATEGORY_CONFIDENCE =
            new BigDecimal("50.00");

    private static final BigDecimal TWO_CATEGORY_CONFIDENCE =
            new BigDecimal("70.00");

    private static final BigDecimal MINIMUM_PAIRED_CONFIDENCE =
            new BigDecimal("70.00");

    private static final BigDecimal MAXIMUM_HEURISTIC_CONFIDENCE =
            new BigDecimal("90.00");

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
     * Both strategies are evaluated independently.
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
     * Pullback is informational only.
     * It does NOT contribute to Strategy 2 direction or confidence.
     *
     * Independent decision evidence:
     * 1. Confirmed support/resistance flip.
     * 2. Confirmed liquidity event (shift/fakeout counted once).
     *
     * MarketTrend direction is informational context only.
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

        // Informational only. Never used in the entry decision.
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
     * Evaluates independent confirmed evidence.
     *
     * Pullback is deliberately excluded.
     *
     * Evidence categories:
     * - Confirmed flip.
     * - Confirmed liquidity event.
     *
     * Shift and fakeout are one category when they describe
     * the same directional liquidity event.
     */
    private Strategy2Decision evaluateStrategy2(
            FlipDetectionService.FlipResult flip,
            ShiftDetectionService.ShiftResult shift,
            FakeoutDetectionService.FakeoutResult fakeout) {

        List<String> bullishEvidence = new ArrayList<>();
        List<String> bearishEvidence = new ArrayList<>();

        // Category 1: confirmed support/resistance role reversal.
        if (isConfirmedFlip(flip)) {

            addEvidence(
                    flip.direction(),
                    "CONFIRMED_FLIP",
                    bullishEvidence,
                    bearishEvidence
            );
        }

        // Category 2: confirmed liquidity event.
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

        // Conflicting confirmed directions.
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

        // One independent category is provisional.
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

        // Two independent categories agree.
        return new Strategy2Decision(
                "CONFIRMED",
                direction,
                false,
                evidence,
                "MULTIPLE_CONFIRMED_STRATEGY_2_EVIDENCE_TYPES_AGREE"
        );
    }

    /**
     * A flip is accepted only when its confirmation reason
     * explicitly indicates that the latest close holds
     * the flipped level.
     */
    private boolean isConfirmedFlip(
            FlipDetectionService.FlipResult flip) {

        return flip != null
                && flip.detected()
                && CONFIRMED_FLIP.equals(flip.reason());
    }

    /**
     * A shift requires the confirmed structural-shift reason.
     */
    private boolean isConfirmedShift(
            ShiftDetectionService.ShiftResult shift) {

        return shift != null
                && shift.detected()
                && CONFIRMED_SHIFT.equals(shift.reason());
    }

    /**
     * A fakeout requires the confirmed reclaim reason.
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
     * Same direction:
     * Count as one category.
     *
     * Different directions:
     * Preserve both directions as conflicting evidence.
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

        // Both signals are confirmed but disagree.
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
     * Converts evidence directions into UP or DOWN.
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
     * Combines two independently evaluated timeframes.
     *
     * Paired decision rules:
     * - Both directions must agree.
     * - Combined heuristic confidence must be at least 70%.
     * - UP produces BUY.
     * - DOWN produces SELL.
     * - Otherwise WAIT.
     *
     * Probability remains null until statistically validated.
     */
    private ForecastPair combine(
            String strategy,
            TimeframeForecast first,
            TimeframeForecast second) {

        boolean agreement =
                first != null
                && second != null
                && first.predictedDirection() != null
                && second.predictedDirection() != null
                && first.predictedDirection().equals(
                        second.predictedDirection()
                )
                && !"NEUTRAL".equals(first.predictedDirection())
                && !"MIXED".equals(first.predictedDirection());

        String direction = agreement
                ? first.predictedDirection()
                : "NEUTRAL";

        // Never represent heuristic confidence as win probability.
        BigDecimal probability = null;
        boolean probabilityValidated = false;

        BigDecimal combinedConfidence = agreement
                ? first.confidencePercentage()
                        .min(second.confidencePercentage())
                : BigDecimal.ZERO;

        String signal = "WAIT";

        if (agreement
                && combinedConfidence.compareTo(
                        MINIMUM_PAIRED_CONFIDENCE) >= 0) {

            if ("UP".equals(direction)) {
                signal = "BUY";
            } else if ("DOWN".equals(direction)) {
                signal = "SELL";
            }
        }

        String reason;

        if (!agreement) {

            reason =
                    "STRATEGY_2_TIMEFRAME_DIRECTIONS_DO_NOT_AGREE";

        } else if (combinedConfidence.compareTo(
                MINIMUM_PAIRED_CONFIDENCE) < 0) {

            reason =
                    "STRATEGY_2_DIRECTIONS_AGREE_BUT_CONFIDENCE_BELOW_70";

        } else {

            reason =
                    "STRATEGY_2_CONFIRMED_DIRECTION_AND_CONFIDENCE";
        }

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

    /**
     * Confidence is a heuristic evidence-strength score.
     *
     * It is NOT a win probability and is NOT statistically calibrated.
     *
     * 0 confirmed categories = 0%
     * 1 confirmed category   = 50%
     * 2 independent categories agreeing = 70%
     *
     * The score is capped at 90%.
     */
    private static BigDecimal calculateConfidence(
            String status,
            List<String> evidence) {

        if ("MIXED".equals(status)
                || evidence == null
                || evidence.isEmpty()) {

            return NO_EVIDENCE_CONFIDENCE;
        }

        int categories = evidence.size();

        if (categories < MINIMUM_CONFIRMED_EVIDENCE) {
            return ONE_CATEGORY_CONFIDENCE;
        }

        BigDecimal confidence = TWO_CATEGORY_CONFIDENCE
                .add(
                        new BigDecimal("10.00")
                                .multiply(
                                        BigDecimal.valueOf(categories - 2L)
                                )
                );

        return confidence.min(MAXIMUM_HEURISTIC_CONFIDENCE);
    }

    public record Strategy2Decision(
            String status,
            String direction,
            boolean confirmsStrategy1,
            List<String> confirmedEvidence,
            String reason
    ) {

        /**
         * Heuristic confidence for this timeframe.
         */
        public BigDecimal confidencePercentage() {
            return calculateConfidence(status, confirmedEvidence);
        }
    }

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
    ) {

        /**
         * Confidence percentage for this timeframe.
         */
        public BigDecimal confidencePercentage() {
            return strategy2Decision == null
                    ? BigDecimal.ZERO
                    : strategy2Decision.confidencePercentage();
        }
    }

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
    ) {

        /**
         * Combined confidence uses the weaker timeframe.
         *
         * If directions disagree, combined confidence is zero.
         */
        public BigDecimal confidencePercentage() {

            if (!directionAgreement
                    || firstTimeframe == null
                    || secondTimeframe == null) {

                return BigDecimal.ZERO;
            }

            return firstTimeframe.confidencePercentage()
                    .min(secondTimeframe.confidencePercentage());
        }
    }

    public record MultiTimeframeForecast(
            String symbol,
            ForecastPair shortTerm,
            ForecastPair longTerm,
            OffsetDateTime generatedAt
    ) {}
}
