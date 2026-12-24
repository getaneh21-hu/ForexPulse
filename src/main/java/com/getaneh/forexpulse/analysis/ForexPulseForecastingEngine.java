
package com.getaneh.forexpulse.analysis;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger log =
            LoggerFactory.getLogger(ForexPulseForecastingEngine.class);

    private static final Set<String> SUPPORTED_TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

    private static final BigDecimal MINIMUM_PAIRED_CONFIDENCE =
            new BigDecimal("70.00");

    private static final String CONFIRMED_FLIP =
            "ROLE_REVERSAL_CONFIRMED_AND_LATEST_CLOSE_HOLDS_FLIPPED_LEVEL";

    private static final String CONFIRMED_SHIFT =
            "BULLISH_STRUCTURAL_SHIFT_CONFIRMED_BY_RESISTANCE_BREAK";

    private static final String CONFIRMED_BEARISH_SHIFT =
            "BEARISH_STRUCTURAL_SHIFT_CONFIRMED_BY_SUPPORT_BREAK";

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

    public MultiTimeframeForecast analyze(String symbol) {

        String normalizedSymbol = normalizeSymbol(symbol);

        TimeframeForecast fifteenMinute =
                analyzeTimeframeSafely(normalizedSymbol, "15M");

        TimeframeForecast fourHour =
                analyzeTimeframeSafely(normalizedSymbol, "4H");

        TimeframeForecast oneHour =
                analyzeTimeframeSafely(normalizedSymbol, "1H");

        TimeframeForecast oneDay =
                analyzeTimeframeSafely(normalizedSymbol, "1D");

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
     * Analyzes one timeframe independently.
     *
     * Expected market-data availability failures become UNAVAILABLE.
     * Exceptions from strategy detectors are not swallowed.
     */
    public TimeframeForecast analyzeTimeframeSafely(
            String symbol,
            String timeframe) {

        String normalizedSymbol = normalizeSymbol(symbol);
        String normalizedTimeframe = normalizeTimeframe(timeframe);

        MarketTrendService.MarketAnalysisContext context;

        try {
            context = marketTrendService.analyzeContext(
                    normalizedSymbol,
                    normalizedTimeframe
            );

        } catch (IllegalArgumentException | IllegalStateException exception) {

            log.warn(
                    "Market data unavailable for symbol={} timeframe={}: {}",
                    normalizedSymbol,
                    normalizedTimeframe,
                    exception.getMessage()
            );

            return unavailableTimeframe(
                    normalizedSymbol,
                    normalizedTimeframe,
                    "TIMEFRAME_MARKET_DATA_UNAVAILABLE"
            );
        }

        if (context == null || context.trend() == null) {

            log.warn(
                    "Market analysis context unavailable for symbol={} timeframe={}.",
                    normalizedSymbol,
                    normalizedTimeframe
            );

            return unavailableTimeframe(
                    normalizedSymbol,
                    normalizedTimeframe,
                    "TIMEFRAME_MARKET_ANALYSIS_UNAVAILABLE"
            );
        }

        return analyzeTimeframeWithContext(
                normalizedSymbol,
                normalizedTimeframe,
                context
        );
    }

    /**
     * Direct analysis method retained for callers that require
     * an exception when market data is unavailable.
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

        return analyzeTimeframeWithContext(
                normalizedSymbol,
                normalizedTimeframe,
                context
        );
    }

    private TimeframeForecast analyzeTimeframeWithContext(
            String normalizedSymbol,
            String normalizedTimeframe,
            MarketTrendService.MarketAnalysisContext context) {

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
                        supportResistance
                );

        FakeoutDetectionService.FakeoutResult fakeout =
                fakeoutDetectionService.analyze(context);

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

    private TimeframeForecast unavailableTimeframe(
            String symbol,
            String timeframe,
            String reason) {

        Strategy2Decision unavailableDecision =
                new Strategy2Decision(
                        "UNAVAILABLE",
                        "UNAVAILABLE",
                        false,
                        List.of(),
                        reason,
                        BigDecimal.ZERO,
                        List.of()
                );

        return new TimeframeForecast(
                symbol,
                timeframe,
                "UNAVAILABLE",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                unavailableDecision,
                OffsetDateTime.now()
        );
    }

    private Strategy2Decision evaluateStrategy2(
            FlipDetectionService.FlipResult flip,
            ShiftDetectionService.ShiftResult shift,
            FakeoutDetectionService.FakeoutResult fakeout) {

        List<DetectorEvidence> validEvidence = new ArrayList<>();

        addDetectorEvidence(
                validEvidence,
                isConfirmedFlip(flip),
                flip == null ? null : flip.strategyId(),
                flip == null ? null : flip.strategyName(),
                flip == null ? null : flip.direction(),
                flip == null ? null : flip.confidenceScore(),
                flip == null ? null : flip.confirmationTime(),
                "CONFIRMED_FLIP"
        );

        addDetectorEvidence(
                validEvidence,
                isConfirmedShift(shift),
                shift == null ? null : shift.strategyId(),
                shift == null ? null : shift.strategyName(),
                shift == null ? null : shift.direction(),
                shift == null ? null : shift.confidenceScore(),
                shift == null ? null : shift.confirmationTime(),
                "CONFIRMED_SHIFT"
        );

        addDetectorEvidence(
                validEvidence,
                isConfirmedFakeout(fakeout),
                fakeout == null ? null : fakeout.strategyId(),
                fakeout == null ? null : fakeout.strategyName(),
                fakeout == null ? null : fakeout.direction(),
                fakeout == null ? null : fakeout.confidenceScore(),
                fakeout == null ? null : fakeout.confirmationTime(),
                "CONFIRMED_FAKEOUT"
        );

        List<String> evidenceNames = validEvidence.stream()
                .map(DetectorEvidence::name)
                .toList();

        boolean hasUp = validEvidence.stream()
                .anyMatch(item -> "UP".equals(item.direction()));

        boolean hasDown = validEvidence.stream()
                .anyMatch(item -> "DOWN".equals(item.direction()));

        if (hasUp && hasDown) {
            return new Strategy2Decision(
                    "MIXED",
                    "MIXED",
                    false,
                    evidenceNames,
                    "STRATEGY_2_HAS_CONFLICTING_CONFIRMED_DETECTORS",
                    BigDecimal.ZERO,
                    List.of()
            );
        }

        if (validEvidence.isEmpty()) {
            return new Strategy2Decision(
                    "WAITING",
                    "NEUTRAL",
                    false,
                    List.of(),
                    "NO_CONFIRMED_STRATEGY_2_EVIDENCE",
                    BigDecimal.ZERO,
                    List.of()
            );
        }

        String direction = hasUp ? "UP" : "DOWN";

        BigDecimal confidence = validEvidence.stream()
                .filter(item -> direction.equals(item.direction()))
                .map(DetectorEvidence::confidence)
                .max(BigDecimal::compareTo)
                .orElse(BigDecimal.ZERO);

        String status =
                confidence.compareTo(MINIMUM_PAIRED_CONFIDENCE) >= 0
                        ? "CONFIRMED"
                        : "PROVISIONAL";

        String reason = "CONFIRMED".equals(status)
                ? "HIGHEST_INDEPENDENT_DETECTOR_CONFIDENCE_AT_OR_ABOVE_70"
                : "HIGHEST_INDEPENDENT_DETECTOR_CONFIDENCE_BELOW_70";

        List<ContributingStrategy> contributingStrategies =
                validEvidence.stream()
                        .filter(item ->
                                direction.equals(item.direction()))
                        .map(DetectorEvidence::toContributingStrategy)
                        .toList();

        return new Strategy2Decision(
                status,
                direction,
                false,
                evidenceNames,
                reason,
                confidence,
                contributingStrategies
        );
    }

    private void addDetectorEvidence(
            List<DetectorEvidence> evidence,
            boolean confirmed,
            String strategyId,
            String strategyName,
            String rawDirection,
            BigDecimal rawConfidence,
            OffsetDateTime confirmationTime,
            String name) {

        if (!confirmed) {
            return;
        }

        if (strategyId == null || strategyId.isBlank()
                || strategyName == null || strategyName.isBlank()
                || confirmationTime == null) {

            throw new IllegalStateException(
                    "Confirmed detector " + name
                            + " has incomplete strategy metadata."
            );
        }

        String direction = normalizeEvidenceDirection(rawDirection);

        if (direction == null
                || rawConfidence == null
                || rawConfidence.compareTo(BigDecimal.ZERO) <= 0
                || rawConfidence.compareTo(new BigDecimal("100")) > 0) {

            throw new IllegalStateException(
                    "Confirmed detector " + name
                            + " has invalid direction or confidence."
            );
        }

        evidence.add(new DetectorEvidence(
                name,
                strategyId,
                strategyName,
                direction,
                displayDirection(direction),
                rawConfidence,
                confirmationTime
        ));
    }

    private boolean isConfirmedFlip(
            FlipDetectionService.FlipResult flip) {

        return flip != null
                && flip.detected()
                && CONFIRMED_FLIP.equals(flip.reason());
    }

    private boolean isConfirmedShift(
            ShiftDetectionService.ShiftResult shift) {

        if (shift == null || !shift.detected()) {
            return false;
        }

        return (CONFIRMED_SHIFT.equals(shift.reason())
                && "BULLISH".equalsIgnoreCase(shift.direction()))
                || (CONFIRMED_BEARISH_SHIFT.equals(shift.reason())
                && "BEARISH".equalsIgnoreCase(shift.direction()));
    }

    private boolean isConfirmedFakeout(
            FakeoutDetectionService.FakeoutResult fakeout) {

        if (fakeout == null || !fakeout.detected()) {
            return false;
        }

        return (CONFIRMED_BULLISH_FAKEOUT.equals(fakeout.reason())
                && "BULLISH".equalsIgnoreCase(fakeout.direction()))
                || (CONFIRMED_BEARISH_FAKEOUT.equals(fakeout.reason())
                && "BEARISH".equalsIgnoreCase(fakeout.direction()));
    }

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

    private String displayDirection(String direction) {
        return "UP".equals(direction) ? "BULLISH" : "BEARISH";
    }

    private record DetectorEvidence(
            String name,
            String strategyId,
            String strategyName,
            String direction,
            String displayDirection,
            BigDecimal confidence,
            OffsetDateTime confirmationTime) {

        private ContributingStrategy toContributingStrategy() {
            return new ContributingStrategy(
                    strategyId,
                    strategyName,
                    displayDirection,
                    confidence,
                    confirmationTime
            );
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

    private ForecastPair combine(
            String strategy,
            TimeframeForecast first,
            TimeframeForecast second) {

        boolean firstAvailable =
                first != null && first.available();

        boolean secondAvailable =
                second != null && second.available();

        boolean agreement =
                firstAvailable
                        && secondAvailable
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

        BigDecimal probability = null;
        boolean probabilityValidated = false;

        BigDecimal combinedConfidence = agreement
                ? first.confidencePercentage()
                        .min(second.confidencePercentage())
                : BigDecimal.ZERO;

        String signal = "WAIT";
        String reason;

        if (!firstAvailable || !secondAvailable) {

            reason = "TIMEFRAME_DATA_UNAVAILABLE";

        } else if (!agreement) {

            reason =
                    "STRATEGY_2_TIMEFRAME_DIRECTIONS_DO_NOT_AGREE";

        } else if (combinedConfidence.compareTo(
                MINIMUM_PAIRED_CONFIDENCE) < 0) {

            reason =
                    "STRATEGY_2_DIRECTIONS_AGREE_BUT_CONFIDENCE_BELOW_70";

        } else {

            if ("UP".equals(direction)) {
                signal = "BUY";
            } else if ("DOWN".equals(direction)) {
                signal = "SELL";
            }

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

    public record ContributingStrategy(
            String strategyId,
            String strategyName,
            String direction,
            BigDecimal confidenceScore,
            OffsetDateTime confirmationTime
    ) {}

    public record Strategy2Decision(
            String status,
            String direction,
            boolean confirmsStrategy1,
            List<String> confirmedEvidence,
            String reason,
            BigDecimal confidencePercentage,
            List<ContributingStrategy> contributingStrategies
    ) {

        public Strategy2Decision(
                String status,
                String direction,
                boolean confirmsStrategy1,
                List<String> confirmedEvidence,
                String reason,
                BigDecimal confidencePercentage) {

            this(
                    status,
                    direction,
                    confirmsStrategy1,
                    confirmedEvidence,
                    reason,
                    confidencePercentage,
                    List.of()
            );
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

        public boolean available() {
            return !"UNAVAILABLE".equals(predictedDirection);
        }

        public BigDecimal confidencePercentage() {
            return strategy2Decision == null
                    ? BigDecimal.ZERO
                    : strategy2Decision.confidencePercentage();
        }

        public List<ContributingStrategy> contributingStrategies() {
            return strategy2Decision == null
                    ? List.of()
                    : strategy2Decision.contributingStrategies();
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

        public BigDecimal confidencePercentage() {

            if (!directionAgreement
                    || firstTimeframe == null
                    || secondTimeframe == null
                    || !firstTimeframe.available()
                    || !secondTimeframe.available()) {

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
