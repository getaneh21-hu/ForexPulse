
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class ShiftDetectionService {

    private static final String STRATEGY_ID =
            "SUPPORT_RESISTANCE_STRUCTURAL_SHIFT";

    private static final String STRATEGY_NAME =
            "ForexPulse Support and Resistance Structural Shift";

    private static final BigDecimal CONFIRMED_CONFIDENCE =
            new BigDecimal("50.00");

    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final MarketTrendService marketTrendService;
    private final SupportResistanceService supportResistanceService;

    public ShiftDetectionService(
            MarketTrendService marketTrendService,
            SupportResistanceService supportResistanceService) {

        this.marketTrendService = marketTrendService;
        this.supportResistanceService = supportResistanceService;
    }

    public ShiftResult analyze(String symbol, String timeframe) {

        if (symbol == null || symbol.isBlank()
                || timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Symbol and timeframe are required."
            );
        }

        MarketTrendService.MarketAnalysisContext context =
                marketTrendService.analyzeContext(
                        symbol.trim().toUpperCase(Locale.ROOT),
                        timeframe.trim().toUpperCase(Locale.ROOT)
                );

        return analyze(context);
    }

    public ShiftResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        validateContext(context);

        SupportResistanceService.SupportResistanceResult levels =
                supportResistanceService.analyze(context);

        return analyze(context, levels);
    }

    public ShiftResult analyze(
            MarketTrendService.MarketAnalysisContext context,
            SupportResistanceService.SupportResistanceResult levels) {

        validateContext(context);

        MarketTrendService.TrendResult trend = context.trend();

        String symbol = trend.symbol();
        String timeframe = trend.timeframe();

        if (levels == null) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "SUPPORT_RESISTANCE_DATA_UNAVAILABLE", null
            );
        }

        if (!matchesContext(levels, symbol, timeframe)) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "SUPPORT_RESISTANCE_CONTEXT_MISMATCH", null
            );
        }

        List<MarketPrice> candles = getChronologicalCandles(context);

        if (candles.size() < 2) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "INSUFFICIENT_VALID_CANDLES", null
            );
        }

        List<SupportResistanceService.PriceLevel> resistances =
                validLevels(
                        levels.resistanceLevels(),
                        SupportResistanceService.LevelType.RESISTANCE
                );

        List<SupportResistanceService.PriceLevel> supports =
                validLevels(
                        levels.supportLevels(),
                        SupportResistanceService.LevelType.SUPPORT
                );

        if (resistances.isEmpty() && supports.isEmpty()) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "NO_VALID_SUPPORT_OR_RESISTANCE_LEVELS", null
            );
        }

        List<ShiftCandidate> candidates = new ArrayList<>();

        findBullishShifts(candles, resistances, candidates);
        findBearishShifts(candles, supports, candidates);

        if (candidates.isEmpty()) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "NO_CONFIRMED_SUPPORT_RESISTANCE_BREAK", null
            );
        }

        List<ShiftCandidate> latestCandidates =
                candidates.stream()
                        .collect(
                                java.util.stream.Collectors.groupingBy(
                                        ShiftCandidate::confirmationTime
                                )
                        )
                        .entrySet()
                        .stream()
                        .max(java.util.Map.Entry.comparingByKey())
                        .orElseThrow()
                        .getValue();

        boolean bullish = latestCandidates.stream()
                .anyMatch(candidate ->
                        candidate.direction().equals("BULLISH"));

        boolean bearish = latestCandidates.stream()
                .anyMatch(candidate ->
                        candidate.direction().equals("BEARISH"));

        if (bullish && bearish) {
            return result(
                    symbol, timeframe, false, "NEUTRAL",
                    "AMBIGUOUS_OPPOSING_STRUCTURAL_SHIFTS", null
            );
        }

        ShiftCandidate latestCandidate = latestCandidates.get(0);

        return result(
                symbol,
                timeframe,
                true,
                latestCandidate.direction(),
                latestCandidate.direction().equals("BULLISH")
                        ? "BULLISH_STRUCTURAL_SHIFT_CONFIRMED_BY_RESISTANCE_BREAK"
                        : "BEARISH_STRUCTURAL_SHIFT_CONFIRMED_BY_SUPPORT_BREAK",
                latestCandidate.referenceLevel(),
                latestCandidate.confirmationTime()
        );
    }

    private boolean matchesContext(
            SupportResistanceService.SupportResistanceResult levels,
            String symbol,
            String timeframe) {

        return levels.symbol() != null
                && levels.timeframe() != null
                && symbol != null
                && timeframe != null
                && levels.symbol().equalsIgnoreCase(symbol)
                && levels.timeframe().equalsIgnoreCase(timeframe);
    }

    private void findBullishShifts(
            List<MarketPrice> candles,
            List<SupportResistanceService.PriceLevel> resistanceLevels,
            List<ShiftCandidate> candidates) {

        for (SupportResistanceService.PriceLevel level : resistanceLevels) {

            BigDecimal referencePrice = level.upperPrice();

            for (int i = 1; i < candles.size(); i++) {

                MarketPrice previous = candles.get(i - 1);
                MarketPrice current = candles.get(i);

                boolean crossedResistance =
                        previous.getClose().compareTo(referencePrice) <= 0
                                && current.getClose().compareTo(referencePrice) > 0;

                if (!crossedResistance) {
                    continue;
                }

                if (isInvalidatedAfterBreak(
                        candles, i, referencePrice, true)) {
                    continue;
                }

                candidates.add(new ShiftCandidate(
                        "BULLISH",
                        referencePrice,
                        current.getCandleTime()
                ));
            }
        }
    }

    private void findBearishShifts(
            List<MarketPrice> candles,
            List<SupportResistanceService.PriceLevel> supportLevels,
            List<ShiftCandidate> candidates) {

        for (SupportResistanceService.PriceLevel level : supportLevels) {

            BigDecimal referencePrice = level.lowerPrice();

            for (int i = 1; i < candles.size(); i++) {

                MarketPrice previous = candles.get(i - 1);
                MarketPrice current = candles.get(i);

                boolean crossedSupport =
                        previous.getClose().compareTo(referencePrice) >= 0
                                && current.getClose().compareTo(referencePrice) < 0;

                if (!crossedSupport) {
                    continue;
                }

                if (isInvalidatedAfterBreak(
                        candles, i, referencePrice, false)) {
                    continue;
                }

                candidates.add(new ShiftCandidate(
                        "BEARISH",
                        referencePrice,
                        current.getCandleTime()
                ));
            }
        }
    }

    private boolean isInvalidatedAfterBreak(
            List<MarketPrice> candles,
            int breakIndex,
            BigDecimal referencePrice,
            boolean bullish) {

        for (int later = breakIndex + 1;
             later < candles.size();
             later++) {

            BigDecimal close = candles.get(later).getClose();

            if (bullish && close.compareTo(referencePrice) <= 0) {
                return true;
            }

            if (!bullish && close.compareTo(referencePrice) >= 0) {
                return true;
            }
        }

        return false;
    }

    private List<SupportResistanceService.PriceLevel> validLevels(
            List<SupportResistanceService.PriceLevel> levels,
            SupportResistanceService.LevelType expectedType) {

        if (levels == null) {
            return List.of();
        }

        return levels.stream()
                .filter(level -> level != null)
                .filter(level -> level.type() == expectedType)
                .filter(this::hasValidPriceRange)
                .toList();
    }

    private boolean hasValidPriceRange(
            SupportResistanceService.PriceLevel level) {

        BigDecimal lower = level.lowerPrice();
        BigDecimal upper = level.upperPrice();
        BigDecimal average = level.averagePrice();

        return lower != null
                && upper != null
                && average != null
                && lower.signum() > 0
                && upper.compareTo(lower) >= 0
                && average.compareTo(lower) >= 0
                && average.compareTo(upper) <= 0;
    }

    private List<MarketPrice> getChronologicalCandles(
            MarketTrendService.MarketAnalysisContext context) {

        if (context.candlesNewestFirst() == null
                || context.candlesNewestFirst().isEmpty()) {
            return List.of();
        }

        List<MarketPrice> candles =
                new ArrayList<>(context.candlesNewestFirst());

        candles.removeIf(candle -> !hasValidOhlc(candle));

        candles.sort(
                Comparator.comparing(MarketPrice::getCandleTime)
        );

        return candles;
    }

    private boolean hasValidOhlc(MarketPrice candle) {

        if (candle == null
                || candle.getCandleTime() == null
                || candle.getOpen() == null
                || candle.getHigh() == null
                || candle.getLow() == null
                || candle.getClose() == null) {
            return false;
        }

        BigDecimal open = candle.getOpen();
        BigDecimal high = candle.getHigh();
        BigDecimal low = candle.getLow();
        BigDecimal close = candle.getClose();

        return high.compareTo(low) >= 0
                && high.compareTo(open) >= 0
                && high.compareTo(close) >= 0
                && low.compareTo(open) <= 0
                && low.compareTo(close) <= 0;
    }

    private void validateContext(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context and trend are required."
            );
        }
    }

    private ShiftResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            BigDecimal referenceLevel) {

        return result(
                symbol, timeframe, detected, direction,
                reason, referenceLevel, null
        );
    }

    private ShiftResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            BigDecimal referenceLevel,
            OffsetDateTime confirmationTime) {

        return new ShiftResult(
                symbol,
                timeframe,
                detected,
                direction,
                reason,
                STRATEGY_ID,
                STRATEGY_NAME,
                referenceLevel,
                confirmationTime,
                OffsetDateTime.now(),
                detected ? CONFIRMED_CONFIDENCE : ZERO
        );
    }

    private record ShiftCandidate(
            String direction,
            BigDecimal referenceLevel,
            OffsetDateTime confirmationTime) {
    }

    public record ShiftResult(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            String strategyId,
            String strategyName,
            BigDecimal referenceLevel,
            OffsetDateTime confirmationTime,
            OffsetDateTime analyzedAt,
            BigDecimal confidenceScore) {

        /*
         * Compatibility constructor for the previous canonical
         * result signature.
         */
        public ShiftResult(
                String symbol,
                String timeframe,
                boolean detected,
                String direction,
                String reason,
                BigDecimal referenceLevel,
                OffsetDateTime confirmationTime,
                OffsetDateTime analyzedAt,
                BigDecimal confidenceScore) {

            this(
                    symbol,
                    timeframe,
                    detected,
                    direction,
                    reason,
                    STRATEGY_ID,
                    STRATEGY_NAME,
                    referenceLevel,
                    confirmationTime,
                    analyzedAt,
                    confidenceScore
            );
        }

        public ShiftResult(
                String symbol,
                String timeframe,
                boolean detected,
                String direction,
                String reason,
                BigDecimal referenceLevel,
                OffsetDateTime analyzedAt) {

            this(
                    symbol, timeframe, detected, direction, reason,
                    STRATEGY_ID, STRATEGY_NAME,
                    referenceLevel, null, analyzedAt,
                    detected ? CONFIRMED_CONFIDENCE : ZERO
            );
        }

        public ShiftResult(
                String symbol,
                String timeframe,
                boolean detected,
                String direction,
                String reason,
                BigDecimal referenceLevel,
                OffsetDateTime analyzedAt,
                BigDecimal confidenceScore) {

            this(
                    symbol, timeframe, detected, direction, reason,
                    STRATEGY_ID, STRATEGY_NAME,
                    referenceLevel, null, analyzedAt, confidenceScore
            );
        }
    }
}
