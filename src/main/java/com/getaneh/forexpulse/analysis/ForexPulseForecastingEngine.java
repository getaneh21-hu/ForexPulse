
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
     * Strategy 2 uses:
     * - Liquidity
     * - Fakeout
     * - Pullback
     * - Flip
     * - Shift
     * - Support and resistance as key-level context.
     *
     * Strategy 1 is informational only.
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

        // Strategy 2 independently determines the direction.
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
     * Strategy 2 independently evaluates directional evidence.
     * Strategy 1 is not used in this decision.
     */
    private Strategy2Decision evaluateStrategy2(
            PullbackAnalysisService.PullbackResult pullback,
            FlipDetectionService.FlipResult flip,
            ShiftDetectionService.ShiftResult shift,
            FakeoutDetectionService.FakeoutResult fakeout) {

        List<String> bullishEvidence = new ArrayList<>();
        List<String> bearishEvidence = new ArrayList<>();

        // Only confirmed pullbacks count.
        if (pullback != null
                && pullback.detected()
                && pullback.reason() != null
                && pullback.reason().startsWith("CONFIRMED_")) {

            addEvidence(
                    pullback.direction(),
                    "CONFIRMED_PULLBACK",
                    bullishEvidence,
                    bearishEvidence
            );
        }

        // Confirmed support/resistance role reversal.
        if (flip != null && flip.detected()) {
            addEvidence(
                    flip.direction(),
                    "CONFIRMED_FLIP",
                    bullishEvidence,
                    bearishEvidence
            );
        }

        // Confirmed structural shift.
        if (shift != null && shift.detected()) {
            addEvidence(
                    shift.direction(),
                    "CONFIRMED_SHIFT",
                    bullishEvidence,
                    bearishEvidence
            );
        }

        // Confirmed liquidity sweep and reclaim.
        if (fakeout != null && fakeout.detected()) {
            addEvidence(
                    fakeout.direction(),
                    "CONFIRMED_FAKEOUT",
                    bullishEvidence,
                    bearishEvidence
            );
        }

        boolean hasBullishEvidence = !bullishEvidence.isEmpty();
        boolean hasBearishEvidence = !bearishEvidence.isEmpty();

        List<String> evidence = new ArrayList<>();
        evidence.addAll(bullishEvidence);
        evidence.addAll(bearishEvidence);

        if (!hasBullishEvidence && !hasBearishEvidence) {
            return new Strategy2Decision(
                    "WAITING",
                    "NEUTRAL",
                    false,
                    evidence,
                    "NO_CONFIRMED_STRATEGY_2_EVIDENCE"
            );
        }

        // Opposing Strategy 2 evidence produces MIXED.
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

        // One confirmed component gives a provisional direction.
        if (directionalEvidence.size() < MINIMUM_CONFIRMED_EVIDENCE) {
            return new Strategy2Decision(
                    "PROVISIONAL",
                    direction,
                    false,
                    evidence,
                    "ONE_CONFIRMED_EVIDENCE_TYPE_STRATEGY_2_DIRECTION_PROVISIONAL"
            );
        }

        // Two or more distinct components agree.
        return new Strategy2Decision(
                "CONFIRMED",
                direction,
                false,
                evidence,
                "MULTIPLE_CONFIRMED_STRATEGY_2_EVIDENCE_TYPES_AGREE"
        );
    }

    private void addEvidence(
            String direction,
            String evidenceName,
            List<String> bullishEvidence,
            List<String> bearishEvidence) {

        if (direction == null || direction.isBlank()) {
            return;
        }

        switch (direction.trim().toUpperCase(Locale.ROOT)) {
            case "BULLISH", "UP" ->
                    addUnique(bullishEvidence, evidenceName);

            case "BEARISH", "DOWN" ->
                    addUnique(bearishEvidence, evidenceName);

            default -> {
                // Ignore neutral or unsupported directions.
            }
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
