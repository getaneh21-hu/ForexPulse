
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
public class LiquidityAnalysisService {

    private static final int MAX_CANDLES = 300;
    private static final int MIN_CANDLES = 20;

    private static final int MAX_ACTIVE_LEVELS = 3;
    private static final int MAX_SWEPT_LEVELS = 3;

    private static final int RECENT_SWEEP_CANDLES = 3;

    private static final int EQUAL_LEVEL_TOLERANCE_BPS = 10;

    private static final BigDecimal BASIS_POINTS =
            BigDecimal.valueOf(10_000);

    private static final Set<String> SUPPORTED_TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

    private final MarketTrendService marketTrendService;

    public LiquidityAnalysisService(
            MarketTrendService marketTrendService) {
        this.marketTrendService = marketTrendService;
    }

    public LiquidityResult analyze(
            String symbol,
            String timeframe) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        String normalizedTimeframe =
                normalizeTimeframe(timeframe);

        MarketTrendService.MarketAnalysisContext context =
                marketTrendService.analyzeContext(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        return analyze(context);
    }

    public LiquidityResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context is required.");
        }

        MarketTrendService.TrendResult trend = context.trend();

        List<MarketPrice> chronological =
                getChronologicalCandles(context);

        if (chronological.size() < MIN_CANDLES) {
            return new LiquidityResult(
                    trend.symbol(),
                    trend.timeframe(),
                    List.of(),
                    List.of(),
                    new SweepResult(
                            SweepDirection.NONE,
                            null,
                            trend.latestCandleTime(),
                            "Insufficient completed candles for liquidity analysis."
                    ),
                    chronological.size(),
                    OffsetDateTime.now()
            );
        }

        List<LiquidityLevel> detectedLevels =
                detectEqualLevels(context.allSwingPoints());

        // Historical evaluation is intentionally preserved.
        List<LiquidityLevel> evaluatedLevels =
                evaluateLiquidityLevels(
                        chronological,
                        detectedLevels
                );

        BigDecimal latestClose =
                chronological.get(chronological.size() - 1).getClose();

        List<LiquidityLevel> activeLevels =
                evaluatedLevels.stream()
                        .filter(LiquidityLevel::active)
                        .sorted(Comparator.comparing(
                                level -> level.price()
                                        .subtract(latestClose)
                                        .abs()
                        ))
                        .limit(MAX_ACTIVE_LEVELS)
                        .toList();

        List<LiquidityLevel> sweptLevels =
                evaluatedLevels.stream()
                        .filter(level -> !level.active())
                        .sorted(Comparator.comparing(
                                LiquidityLevel::secondCandleTime
                        ).reversed())
                        .limit(MAX_SWEPT_LEVELS)
                        .toList();

        // Current sweep detection only examines the latest
        // three distinct completed candle timestamps.
        List<MarketPrice> recentCandles =
                getRecentSweepCandles(chronological);

        SweepResult latestSweep =
                detectLatestSweep(
                        recentCandles,
                        evaluatedLevels
                );

        return new LiquidityResult(
                trend.symbol(),
                trend.timeframe(),
                List.copyOf(activeLevels),
                List.copyOf(sweptLevels),
                latestSweep,
                chronological.size(),
                OffsetDateTime.now()
        );
    }

    /**
     * Always sort before applying the candle limit.
     * This guarantees that the analysis uses the latest
     * completed candles regardless of repository ordering.
     */
    private List<MarketPrice> getChronologicalCandles(
            MarketTrendService.MarketAnalysisContext context) {

        if (context.candlesNewestFirst() == null) {
            return List.of();
        }

        return context.candlesNewestFirst().stream()
                .filter(this::hasValidOhlc)
                .sorted(Comparator.comparing(
                        MarketPrice::getCandleTime
                ).reversed())
                .limit(MAX_CANDLES)
                .sorted(Comparator.comparing(
                        MarketPrice::getCandleTime
                ))
                .toList();
    }

    /**
     * Returns the latest three distinct valid completed candle timestamps.
     *
     * The input list must already be chronological.
     * Duplicate timestamps are counted only once.
     */
    private List<MarketPrice> getRecentSweepCandles(
            List<MarketPrice> chronologicalCandles) {

        if (chronologicalCandles == null
                || chronologicalCandles.isEmpty()) {
            return List.of();
        }

        List<MarketPrice> distinctCandles = new ArrayList<>();

        OffsetDateTime previousTime = null;

        for (MarketPrice candle : chronologicalCandles) {

            OffsetDateTime candleTime = candle.getCandleTime();

            if (previousTime == null
                    || !previousTime.equals(candleTime)) {

                distinctCandles.add(candle);
                previousTime = candleTime;
            }
        }

        int startIndex = Math.max(
                0,
                distinctCandles.size() - RECENT_SWEEP_CANDLES
        );

        return List.copyOf(
                distinctCandles.subList(
                        startIndex,
                        distinctCandles.size()
                )
        );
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

        return candle.getHigh().compareTo(candle.getLow()) >= 0
                && candle.getHigh().compareTo(candle.getOpen()) >= 0
                && candle.getHigh().compareTo(candle.getClose()) >= 0
                && candle.getLow().compareTo(candle.getOpen()) <= 0
                && candle.getLow().compareTo(candle.getClose()) <= 0;
    }

    /**
     * Groups similar swing prices into liquidity pools.
     *
     * A pool requires at least two swing points of the same type.
     * Intermediate swings at different prices do not prevent
     * two similar highs or lows from forming a pool.
     */
    private List<LiquidityLevel> detectEqualLevels(
            List<MarketTrendService.SwingPoint> swingPoints) {

        if (swingPoints == null || swingPoints.isEmpty()) {
            return List.of();
        }

        List<MarketTrendService.SwingPoint> chronologicalSwings =
                swingPoints.stream()
                        .filter(point ->
                                point != null
                                        && point.price() != null
                                        && point.candleTime() != null
                                        && point.type() != null)
                        .sorted(Comparator.comparing(
                                MarketTrendService.SwingPoint::candleTime
                        ))
                        .toList();

        List<LiquidityLevel> levels = new ArrayList<>();

        List<MarketTrendService.SwingPoint> highs =
                chronologicalSwings.stream()
                        .filter(point ->
                                "HIGH".equalsIgnoreCase(point.type()))
                        .toList();

        List<MarketTrendService.SwingPoint> lows =
                chronologicalSwings.stream()
                        .filter(point ->
                                "LOW".equalsIgnoreCase(point.type()))
                        .toList();

        detectLevels(
                highs,
                LiquidityType.BUY_SIDE,
                "EQUAL_HIGHS",
                levels
        );

        detectLevels(
                lows,
                LiquidityType.SELL_SIDE,
                "EQUAL_LOWS",
                levels
        );

        return removeDuplicateLevels(levels);
    }

    /**
     * Builds non-adjacent equal-high or equal-low clusters.
     *
     * Every candidate must keep the complete cluster range
     * within the configured tolerance. This prevents tolerance
     * drift caused by repeatedly comparing against a moving average.
     */
    private void detectLevels(
            List<MarketTrendService.SwingPoint> points,
            LiquidityType type,
            String pattern,
            List<LiquidityLevel> levels) {

        if (points == null || points.size() < 2) {
            return;
        }

        List<MarketTrendService.SwingPoint> remaining =
                new ArrayList<>(points);

        while (!remaining.isEmpty()) {

            MarketTrendService.SwingPoint anchor =
                    remaining.remove(0);

            List<MarketTrendService.SwingPoint> cluster =
                    new ArrayList<>();

            cluster.add(anchor);

            BigDecimal minimumPrice = anchor.price();
            BigDecimal maximumPrice = anchor.price();

            for (int i = 0; i < remaining.size();) {

                MarketTrendService.SwingPoint candidate =
                        remaining.get(i);

                BigDecimal candidateMinimum =
                        minimumPrice.min(candidate.price());

                BigDecimal candidateMaximum =
                        maximumPrice.max(candidate.price());

                if (isEqual(
                        candidateMinimum,
                        candidateMaximum
                )) {

                    cluster.add(candidate);

                    minimumPrice = candidateMinimum;
                    maximumPrice = candidateMaximum;

                    remaining.remove(i);

                } else {
                    i++;
                }
            }

            addClusterLevel(
                    cluster,
                    type,
                    pattern,
                    levels
            );
        }
    }

    private void addClusterLevel(
            List<MarketTrendService.SwingPoint> cluster,
            LiquidityType type,
            String pattern,
            List<LiquidityLevel> levels) {

        if (cluster == null || cluster.size() < 2) {
            return;
        }

        BigDecimal averagePrice = cluster.stream()
                .map(MarketTrendService.SwingPoint::price)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(
                        BigDecimal.valueOf(cluster.size()),
                        8,
                        RoundingMode.HALF_UP
                );

        OffsetDateTime firstTime =
                cluster.get(0).candleTime();

        OffsetDateTime lastTime =
                cluster.get(cluster.size() - 1).candleTime();

        levels.add(new LiquidityLevel(
                type,
                averagePrice,
                firstTime,
                lastTime,
                pattern,
                true
        ));
    }

    /**
     * Historical liquidity-level evaluation.
     *
     * A level remains classified as swept if any later
     * historical candle swept it.
     */
    private List<LiquidityLevel> evaluateLiquidityLevels(
            List<MarketPrice> candles,
            List<LiquidityLevel> levels) {

        List<LiquidityLevel> evaluated = new ArrayList<>();

        for (LiquidityLevel level : levels) {

            boolean swept = false;

            for (MarketPrice candle : candles) {

                if (!candle.getCandleTime().isAfter(
                        level.secondCandleTime())) {
                    continue;
                }

                if (isSweep(candle, level)) {
                    swept = true;
                    break;
                }
            }

            evaluated.add(new LiquidityLevel(
                    level.type(),
                    level.price(),
                    level.firstCandleTime(),
                    level.secondCandleTime(),
                    level.pattern(),
                    !swept
            ));
        }

        return List.copyOf(evaluated);
    }

    /**
     * A sweep requires price to trade beyond the liquidity level
     * and close back inside the original range.
     *
     * A candle closing beyond the level is not classified as
     * a sweep by this service.
     */
    private boolean isSweep(
            MarketPrice candle,
            LiquidityLevel level) {

        if (!hasValidOhlc(candle)
                || level == null
                || level.type() == null
                || level.price() == null) {
            return false;
        }

        if (level.type() == LiquidityType.BUY_SIDE) {
            return candle.getHigh().compareTo(level.price()) > 0
                    && candle.getClose().compareTo(level.price()) < 0;
        }

        return candle.getLow().compareTo(level.price()) < 0
                && candle.getClose().compareTo(level.price()) > 0;
    }

    /**
     * Finds the latest sweep inside the supplied recent candle window.
     *
     * A sweep is supporting evidence, never an independent
     * BUY or SELL forecast.
     */
    private SweepResult detectLatestSweep(
            List<MarketPrice> recentCandles,
            List<LiquidityLevel> levels) {

        if (recentCandles.isEmpty() || levels.isEmpty()) {
            return noSweep(recentCandles);
        }

        MarketPrice latestSweepCandle = null;
        LiquidityLevel latestSweptLevel = null;

        for (MarketPrice candle : recentCandles) {

            for (LiquidityLevel level : levels) {

                if (!candle.getCandleTime().isAfter(
                        level.secondCandleTime())) {
                    continue;
                }

                if (!isSweep(candle, level)) {
                    continue;
                }

                if (latestSweepCandle == null
                        || candle.getCandleTime().isAfter(
                                latestSweepCandle.getCandleTime())) {

                    latestSweepCandle = candle;
                    latestSweptLevel = level;
                }
            }
        }

        if (latestSweepCandle == null || latestSweptLevel == null) {
            return noSweep(recentCandles);
        }

        SweepDirection direction =
                latestSweptLevel.type() == LiquidityType.BUY_SIDE
                        ? SweepDirection.BEARISH
                        : SweepDirection.BULLISH;

        return new SweepResult(
                direction,
                latestSweptLevel.price(),
                latestSweepCandle.getCandleTime(),
                latestSweptLevel.type()
                        + " liquidity swept and price closed back beyond the level. "
                        + "This is supporting evidence, not a confirmed reversal."
        );
    }

    private SweepResult noSweep(List<MarketPrice> candles) {

        OffsetDateTime latestTime = candles.isEmpty()
                ? null
                : candles.get(candles.size() - 1).getCandleTime();

        return new SweepResult(
                SweepDirection.NONE,
                null,
                latestTime,
                "No recent liquidity sweep detected within the last "
                        + RECENT_SWEEP_CANDLES
                        + " completed candles."
        );
    }

    private boolean isEqual(
            BigDecimal first,
            BigDecimal second) {

        if (first == null || second == null) {
            return false;
        }

        BigDecimal difference =
                first.subtract(second).abs();

        BigDecimal reference =
                first.abs().max(second.abs());

        if (reference.compareTo(BigDecimal.ZERO) == 0) {
            return difference.compareTo(BigDecimal.ZERO) == 0;
        }

        BigDecimal tolerance = reference
                .multiply(BigDecimal.valueOf(
                        EQUAL_LEVEL_TOLERANCE_BPS
                ))
                .divide(
                        BASIS_POINTS,
                        8,
                        RoundingMode.HALF_UP
                );

        return difference.compareTo(tolerance) <= 0;
    }

    private List<LiquidityLevel> removeDuplicateLevels(
            List<LiquidityLevel> levels) {

        List<LiquidityLevel> unique = new ArrayList<>();

        for (LiquidityLevel candidate : levels) {

            boolean duplicate = unique.stream().anyMatch(existing ->
                    existing.type() == candidate.type()
                            && isEqual(
                                    existing.price(),
                                    candidate.price()
                            )
            );

            if (!duplicate) {
                unique.add(candidate);
            }
        }

        return List.copyOf(unique);
    }

    private String normalizeTimeframe(String timeframe) {

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Timeframe is required.");
        }

        String normalized =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!SUPPORTED_TIMEFRAMES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "Unsupported timeframe. Use 15M, 1H, 4H, or 1D.");
        }

        return normalized;
    }

    public enum LiquidityType {
        BUY_SIDE,
        SELL_SIDE
    }

    public enum SweepDirection {
        BULLISH,
        BEARISH,
        NONE
    }

    public record LiquidityLevel(
            LiquidityType type,
            BigDecimal price,
            OffsetDateTime firstCandleTime,
            OffsetDateTime secondCandleTime,
            String pattern,
            boolean active
    ) {}

    public record SweepResult(
            SweepDirection direction,
            BigDecimal sweptLevel,
            OffsetDateTime candleTime,
            String explanation
    ) {}

    public record LiquidityResult(
            String symbol,
            String timeframe,
            List<LiquidityLevel> liquidityLevels,
            List<LiquidityLevel> reservedLevels,
            SweepResult latestSweep,
            int candlesAnalyzed,
            OffsetDateTime analyzedAt
    ) {}
}
