
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class FakeoutDetectionService {

    private static final int EQUAL_LEVEL_TOLERANCE_BPS = 10;
    private static final BigDecimal BASIS_POINTS = BigDecimal.valueOf(10_000);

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

                validCandidates.add(new FakeoutCandidate(
                        direction,
                        level.price(),
                        candle.getCandleTime(),
                        level.side()));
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

        FakeoutCandidate latest = latestCandidates.get(0);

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
                latest.confirmationTime());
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
                    || point.price().compareTo(BigDecimal.ZERO) <= 0) {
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

        if (result.isEmpty()) {
            return List.of();
        }

        addEqualLevelPools(result);

        return result;
    }

    private void addEqualLevelPools(
            List<ReferenceLevel> references) {

        for (String side : List.of("HIGH", "LOW")) {

            List<ReferenceLevel> typedLevels =
                    references.stream()
                            .filter(level -> side.equals(level.side()))
                            .sorted(Comparator.comparing(
                                    ReferenceLevel::price))
                            .toList();

            int index = 0;

            while (index < typedLevels.size()) {

                ReferenceLevel anchor = typedLevels.get(index);

                List<ReferenceLevel> group = new ArrayList<>();
                group.add(anchor);

                int next = index + 1;

                while (next < typedLevels.size()) {

                    ReferenceLevel candidate = typedLevels.get(next);

                    if (!isEqual(anchor.price(), candidate.price())) {
                        break;
                    }

                    group.add(candidate);
                    next++;
                }

                if (group.size() >= 2) {

                    BigDecimal total = BigDecimal.ZERO;
                    OffsetDateTime formedAt = null;

                    for (ReferenceLevel level : group) {

                        total = total.add(level.price());

                        if (formedAt == null
                                || level.formedAt().isAfter(formedAt)) {
                            formedAt = level.formedAt();
                        }
                    }

                    BigDecimal average = total.divide(
                            BigDecimal.valueOf(group.size()),
                            8,
                            RoundingMode.HALF_UP);

                    references.add(new ReferenceLevel(
                            side,
                            average,
                            formedAt));
                }

                index = next;
            }
        }
    }

    private boolean isEqual(
            BigDecimal first,
            BigDecimal second) {

        BigDecimal reference =
                first.abs().max(second.abs());

        if (reference.compareTo(BigDecimal.ZERO) == 0) {
            return first.compareTo(second) == 0;
        }

        BigDecimal tolerance = reference
                .multiply(BigDecimal.valueOf(
                        EQUAL_LEVEL_TOLERANCE_BPS))
                .divide(
                        BASIS_POINTS,
                        8,
                        RoundingMode.HALF_UP);

        return first.subtract(second)
                .abs()
                .compareTo(tolerance) <= 0;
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
                null);
    }

    private FakeoutResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            BigDecimal level,
            OffsetDateTime confirmationTime) {

        return new FakeoutResult(
                symbol,
                timeframe,
                detected,
                direction,
                reason,
                level,
                confirmationTime,
                OffsetDateTime.now(),
                detected
                        ? new BigDecimal("50.00")
                        : BigDecimal.ZERO);
    }

    private record ReferenceLevel(
            String side,
            BigDecimal price,
            OffsetDateTime formedAt) {
    }

    private record FakeoutCandidate(
            String direction,
            BigDecimal level,
            OffsetDateTime confirmationTime,
            String side) {
    }

    public record FakeoutResult(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            BigDecimal liquidityLevel,
            OffsetDateTime confirmationTime,
            OffsetDateTime analyzedAt,
            BigDecimal confidenceScore) {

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
                    liquidityLevel,
                    null,
                    analyzedAt,
                    detected
                            ? new BigDecimal("50.00")
                            : BigDecimal.ZERO);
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
                    liquidityLevel,
                    null,
                    analyzedAt,
                    confidenceScore);
        }
    }
}
