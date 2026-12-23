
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
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class FakeoutDetectionService {

    private static final String STRATEGY_ID = "LIQUIDITY_SWEEP_RECLAIM";
    private static final String STRATEGY_NAME =
            "ForexPulse Liquidity Sweep and Reclaim";

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal FIFTY = new BigDecimal("50.00");
    private static final BigDecimal SIXTY = new BigDecimal("60.00");
    private static final BigDecimal SEVENTY = new BigDecimal("70.00");
    private static final BigDecimal EIGHTY = new BigDecimal("80.00");
    private static final BigDecimal NINETY = new BigDecimal("90.00");
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private static final BigDecimal MIN_RECLAIM_STRENGTH =
            new BigDecimal("0.25");

    private static final Set<String> CONFIRMED_HIGH_CLASSIFICATIONS =
            Set.of("CONFIRMED", "FIRST_HIGH", "HH", "LH", "EQUAL_HIGH");

    private static final Set<String> CONFIRMED_LOW_CLASSIFICATIONS =
            Set.of("CONFIRMED", "FIRST_LOW", "HL", "LL", "EQUAL_LOW");

    private final MarketTrendService marketTrendService;

    public FakeoutDetectionService(MarketTrendService marketTrendService) {
        this.marketTrendService = marketTrendService;
    }

    public FakeoutResult analyze(String symbol, String timeframe) {

        if (symbol == null || symbol.isBlank()
                || timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Symbol and timeframe are required.");
        }

        MarketTrendService.MarketAnalysisContext context =
                marketTrendService.analyzeContext(
                        symbol.trim().toUpperCase(Locale.ROOT),
                        timeframe.trim().toUpperCase(Locale.ROOT));

        return analyze(context);
    }

    public FakeoutResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        validateContext(context);

        String symbol = context.trend().symbol();
        String timeframe = context.trend().timeframe();

        List<MarketPrice> candles = chronologicalCandles(context);

        List<ReferenceLevel> levels =
                referenceLevels(context.allSwingPoints());

        if (candles.isEmpty() || levels.isEmpty()) {
            return neutral(
                    symbol,
                    timeframe,
                    "NO_VALID_CONFIRMED_SWING_LEVELS_OR_CANDLES");
        }

        List<FakeoutCandidate> validCandidates = new ArrayList<>();

        for (ReferenceLevel level : levels) {

            for (int i = 0; i < candles.size(); i++) {

                MarketPrice candle = candles.get(i);

                if (!candle.getCandleTime().isAfter(level.formedAt())) {
                    continue;
                }

                boolean swept;
                boolean reclaimed;

                if ("HIGH".equals(level.side())) {

                    swept = candle.getHigh().compareTo(level.price()) > 0;

                    reclaimed = candle.getClose()
                            .compareTo(level.price()) < 0;

                } else {

                    swept = candle.getLow().compareTo(level.price()) < 0;

                    reclaimed = candle.getClose()
                            .compareTo(level.price()) > 0;
                }

                if (!swept || !reclaimed) {
                    continue;
                }

                if (isInvalidated(level, candles, i)) {
                    continue;
                }

                String direction = "HIGH".equals(level.side())
                        ? "BEARISH"
                        : "BULLISH";

                BigDecimal confidence =
                        calculateConfidence(direction, candle, candles, i);

                BigDecimal sweepPrice = "HIGH".equals(level.side())
                        ? candle.getHigh()
                        : candle.getLow();

                validCandidates.add(new FakeoutCandidate(
                        direction,
                        level.price(),
                        sweepPrice,
                        candle.getClose(),
                        candle.getCandleTime(),
                        confidence));
                        break;
            }
        }

        if (validCandidates.isEmpty()) {
            return neutral(
                    symbol,
                    timeframe,
                    "NO_VALID_SWEEP_RECLAIM_PATTERN");
        }

        OffsetDateTime latestConfirmationTime =
                validCandidates.stream()
                        .map(FakeoutCandidate::confirmationTime)
                        .max(OffsetDateTime::compareTo)
                        .orElseThrow();

        List<FakeoutCandidate> latestCandidates =
                validCandidates.stream()
                        .filter(candidate ->
                                candidate.confirmationTime()
                                        .equals(latestConfirmationTime))
                        .toList();

        boolean bullish = latestCandidates.stream()
                .anyMatch(candidate ->
                        "BULLISH".equals(candidate.direction()));

        boolean bearish = latestCandidates.stream()
                .anyMatch(candidate ->
                        "BEARISH".equals(candidate.direction()));

        if (bullish && bearish) {
            return neutral(
                    symbol,
                    timeframe,
                    "AMBIGUOUS_OPPOSING_FAKEOUTS");
        }

        FakeoutCandidate latest = latestCandidates.stream()
                .max(Comparator.comparing(
                        FakeoutCandidate::confidence))
                .orElseThrow();

        String reason = "BULLISH".equals(latest.direction())
                ? "BULLISH_FAKEOUT_CONFIRMED_AFTER_SELL_SIDE_SWEEP_AND_RECLAIM"
                : "BEARISH_FAKEOUT_CONFIRMED_AFTER_BUY_SIDE_SWEEP_AND_RECLAIM";

        return result(
                symbol,
                timeframe,
                true,
                latest.direction(),
                reason,
                latest.level(),
                latest.sweepPrice(),
                latest.reclaimClosePrice(),
                latest.confirmationTime(),
                latest.confidence());
    }

    private BigDecimal calculateConfidence(
            String direction,
            MarketPrice confirmationCandle,
            List<MarketPrice> candles,
            int confirmationIndex) {

        // 50%: the sweep and reclaim have already been confirmed.
        BigDecimal confidence = FIFTY;

        BigDecimal candleRange =
                confirmationCandle.getHigh()
                        .subtract(confirmationCandle.getLow());

        if (candleRange.compareTo(ZERO) <= 0) {
            return confidence;
        }

        BigDecimal reclaimDistance;

        if ("BULLISH".equals(direction)) {
            reclaimDistance = confirmationCandle.getClose()
                    .subtract(confirmationCandle.getLow());
        } else {
            reclaimDistance = confirmationCandle.getHigh()
                    .subtract(confirmationCandle.getClose());
        }

        // 60%: reclaim close is at least 25% into the candle range
        // in the fakeout direction, measured from the swept extreme.
        BigDecimal reclaimStrength = reclaimDistance.divide(
                candleRange,
                8,
                java.math.RoundingMode.HALF_UP);

        if (reclaimStrength.compareTo(MIN_RECLAIM_STRENGTH) < 0) {
            return confidence;
        }

        confidence = SIXTY;

        // 70%: the next candle closes beyond the reclaim candle's close
        // in the fakeout direction.
        if (confirmationIndex + 1 >= candles.size()) {
            return confidence;
        }

        MarketPrice firstFollowThrough =
                candles.get(confirmationIndex + 1);

        if (!closesFurtherInDirection(
                direction,
                firstFollowThrough.getClose(),
                confirmationCandle.getClose())) {
            return confidence;
        }

        confidence = SEVENTY;

        // 80%: the second follow-through candle also closes further
        // in the same direction than the first follow-through candle.
        if (confirmationIndex + 2 >= candles.size()) {
            return confidence;
        }

        MarketPrice secondFollowThrough =
                candles.get(confirmationIndex + 2);

        if (!closesFurtherInDirection(
                direction,
                secondFollowThrough.getClose(),
                firstFollowThrough.getClose())) {
            return confidence;
        }

        confidence = EIGHTY;

        // 90%: after both follow-through closes, price breaks the
        // reclaim candle's opposite extreme in the fakeout direction.
        for (int i = confirmationIndex + 3; i < candles.size(); i++) {

            MarketPrice laterCandle = candles.get(i);

            boolean brokeOppositeExtreme;

            if ("BULLISH".equals(direction)) {
                brokeOppositeExtreme =
                        laterCandle.getHigh().compareTo(
                                confirmationCandle.getHigh()) > 0;
            } else {
                brokeOppositeExtreme =
                        laterCandle.getLow().compareTo(
                                confirmationCandle.getLow()) < 0;
            }

            if (brokeOppositeExtreme) {
                return NINETY;
            }
        }

        return confidence;
    }

    private boolean closesFurtherInDirection(
            String direction,
            BigDecimal currentClose,
            BigDecimal previousClose) {

        if ("BULLISH".equals(direction)) {
            return currentClose.compareTo(previousClose) > 0;
        }

        return currentClose.compareTo(previousClose) < 0;
    }

    private boolean isInvalidated(
            ReferenceLevel level,
            List<MarketPrice> candles,
            int confirmationIndex) {

        for (int i = confirmationIndex + 1; i < candles.size(); i++) {

            BigDecimal close = candles.get(i).getClose();

            if ("HIGH".equals(level.side())) {

                if (close.compareTo(level.price()) >= 0) {
                    return true;
                }

            } else {

                if (close.compareTo(level.price()) <= 0) {
                    return true;
                }
            }
        }

        return false;
    }

    private List<ReferenceLevel> referenceLevels(
            List<MarketTrendService.SwingPoint> swingPoints) {

        if (swingPoints == null || swingPoints.isEmpty()) {
            return List.of();
        }

        List<ReferenceLevel> result = new ArrayList<>();

        for (MarketTrendService.SwingPoint point : swingPoints) {

            if (point == null
                    || point.price() == null
                    || point.candleTime() == null
                    || point.type() == null
                    || point.classification() == null
                    || point.price().compareTo(ZERO) <= 0) {
                continue;
            }

            String side = point.type().trim().toUpperCase(Locale.ROOT);

            String classification = point.classification()
                    .trim()
                    .toUpperCase(Locale.ROOT);

            if ("HIGH".equals(side)
                    && CONFIRMED_HIGH_CLASSIFICATIONS.contains(classification)) {

                result.add(new ReferenceLevel(
                        "HIGH",
                        point.price(),
                        point.candleTime()));

            } else if ("LOW".equals(side)
                    && CONFIRMED_LOW_CLASSIFICATIONS.contains(classification)) {

                result.add(new ReferenceLevel(
                        "LOW",
                        point.price(),
                        point.candleTime()));
            }
        }

        // Keep actual confirmed swing prices.
        // Do not create synthetic averaged or grouped liquidity levels.
        return result.stream()
                .distinct()
                .sorted(Comparator
                        .comparing(ReferenceLevel::formedAt)
                        .thenComparing(ReferenceLevel::side)
                        .thenComparing(ReferenceLevel::price))
                .toList();
    }

    private List<MarketPrice> chronologicalCandles(
            MarketTrendService.MarketAnalysisContext context) {

        if (context.candlesNewestFirst() == null) {
            return List.of();
        }

        List<MarketPrice> candles =
                new ArrayList<>(context.candlesNewestFirst());

        candles.removeIf(candle -> !validOhlc(candle));

        candles.sort(Comparator.comparing(
                MarketPrice::getCandleTime));

        return candles;
    }

    private boolean validOhlc(MarketPrice candle) {

        return candle != null
                && candle.getCandleTime() != null
                && candle.getOpen() != null
                && candle.getHigh() != null
                && candle.getLow() != null
                && candle.getClose() != null
                && candle.getHigh().compareTo(candle.getLow()) >= 0
                && candle.getHigh().compareTo(candle.getOpen()) >= 0
                && candle.getHigh().compareTo(candle.getClose()) >= 0
                && candle.getLow().compareTo(candle.getOpen()) <= 0
                && candle.getLow().compareTo(candle.getClose()) <= 0;
    }

    private void validateContext(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context and trend are required.");
        }
    }

    private FakeoutResult neutral(
            String symbol,
            String timeframe,
            String reason) {

        return result(
                symbol,
                timeframe,
                false,
                "NEUTRAL",
                reason,
                null,
                null,
                null,
                null,
                ZERO);
    }

    private FakeoutResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            BigDecimal level,
            BigDecimal sweepPrice,
            BigDecimal reclaimClosePrice,
            OffsetDateTime confirmationTime,
            BigDecimal confidence) {

        return new FakeoutResult(
                symbol,
                timeframe,
                detected,
                direction,
                reason,
                STRATEGY_ID,
                STRATEGY_NAME,
                level,
                sweepPrice,
                reclaimClosePrice,
                confirmationTime,
                OffsetDateTime.now(),
                confidence);
    }

    private record ReferenceLevel(
            String side,
            BigDecimal price,
            OffsetDateTime formedAt) {
    }

    private record FakeoutCandidate(
            String direction,
            BigDecimal level,
            BigDecimal sweepPrice,
            BigDecimal reclaimClosePrice,
            OffsetDateTime confirmationTime,
            BigDecimal confidence) {
    }

    public record FakeoutResult(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            String strategyId,
            String strategyName,
            BigDecimal liquidityLevel,
            BigDecimal sweepPrice,
            BigDecimal reclaimClosePrice,
            OffsetDateTime confirmationTime,
            OffsetDateTime analyzedAt,
            BigDecimal confidenceScore) {

        // Compatibility constructor for existing callers using the
        // previous canonical result fields.
        public FakeoutResult(
                String symbol,
                String timeframe,
                boolean detected,
                String direction,
                String reason,
                BigDecimal liquidityLevel,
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
                    liquidityLevel,
                    null,
                    null,
                    confirmationTime,
                    analyzedAt,
                    confidenceScore);
        }

        public FakeoutResult(
                String symbol,
                String timeframe,
                boolean detected,
                String direction,
                String reason,
                BigDecimal liquidityLevel,
                OffsetDateTime analyzedAt) {

            this(
                    symbol,
                    timeframe,
                    detected,
                    direction,
                    reason,
                    STRATEGY_ID,
                    STRATEGY_NAME,
                    liquidityLevel,
                    null,
                    null,
                    null,
                    analyzedAt,
                    detected ? FIFTY : ZERO);
        }

        public FakeoutResult(
                String symbol,
                String timeframe,
                boolean detected,
                String direction,
                String reason,
                BigDecimal liquidityLevel,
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
                    liquidityLevel,
                    null,
                    null,
                    null,
                    analyzedAt,
                    confidenceScore);
        }
    }
}
