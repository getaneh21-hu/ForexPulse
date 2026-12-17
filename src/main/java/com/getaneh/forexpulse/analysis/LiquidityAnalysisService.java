
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class LiquidityAnalysisService {

    private static final int MAX_CANDLES = 300;
    private static final int MIN_CANDLES = 20;

    private static final int EQUAL_LEVEL_TOLERANCE_BPS = 10;

    /**
     * Compatibility entry point.
     *
     * Creates one shared context through MarketTrendService.
     */
    public LiquidityResult analyze(
            String symbol,
            String timeframe) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required."
            );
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

    private final MarketTrendService marketTrendService;

    public LiquidityAnalysisService(
            MarketTrendService marketTrendService) {

        this.marketTrendService = marketTrendService;
    }

    /**
     * Analyzes liquidity using the shared market context.
     *
     * No additional database queries are performed.
     */
    public LiquidityResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context is required."
            );
        }

        MarketTrendService.TrendResult trend =
                context.trend();

        String symbol = trend.symbol();
        String timeframe = trend.timeframe();

        // Context candles are newest first.
        List<MarketPrice> newestFirst =
                context.candlesNewestFirst();

        List<MarketPrice> chronological =
                new ArrayList<>(
                        newestFirst.subList(
                                0,
                                Math.min(newestFirst.size(), MAX_CANDLES)
                        )
                );

        Collections.reverse(chronological);

        if (chronological.size() < MIN_CANDLES) {
            return new LiquidityResult(
                    symbol,
                    timeframe,
                    List.of(),
                    List.of(),
                    null,
                    chronological.size(),
                    OffsetDateTime.now()
            );
        }

        // MarketTrendService is the authoritative source
        // for confirmed swing highs and swing lows.
        List<MarketTrendService.SwingPoint> swingPoints =
                trend.swingPoints();

        List<LiquidityLevel> levels =
                detectEqualLevels(swingPoints);

        SweepResult latestSweep =
                detectLatestSweep(chronological, levels);

        List<LiquidityLevel> activeLevels = levels.stream()
                .filter(LiquidityLevel::active)
                .toList();

        List<LiquidityLevel> sweptLevels = levels.stream()
                .filter(level -> !level.active())
                .toList();

        return new LiquidityResult(
                symbol,
                timeframe,
                List.copyOf(activeLevels),
                List.copyOf(sweptLevels),
                latestSweep,
                chronological.size(),
                OffsetDateTime.now()
        );
    }

    /**
     * Detects equal highs and equal lows from confirmed
     * market-trend swing points.
     */
    private List<LiquidityLevel> detectEqualLevels(
            List<MarketTrendService.SwingPoint> swingPoints) {

        if (swingPoints == null || swingPoints.isEmpty()) {
            return List.of();
        }

        List<LiquidityLevel> levels = new ArrayList<>();

        List<MarketTrendService.SwingPoint> highs =
                swingPoints.stream()
                        .filter(point -> "HIGH".equals(point.type()))
                        .toList();

        List<MarketTrendService.SwingPoint> lows =
                swingPoints.stream()
                        .filter(point -> "LOW".equals(point.type()))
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

    private void detectLevels(
            List<MarketTrendService.SwingPoint> points,
            LiquidityType type,
            String pattern,
            List<LiquidityLevel> levels) {

        for (int i = 1; i < points.size(); i++) {

            MarketTrendService.SwingPoint previous =
                    points.get(i - 1);

            MarketTrendService.SwingPoint current =
                    points.get(i);

            if (!isEqual(previous.price(), current.price())) {
                continue;
            }

            levels.add(new LiquidityLevel(
                    type,
                    average(previous.price(), current.price()),
                    previous.candleTime(),
                    current.candleTime(),
                    pattern,
                    true
            ));
        }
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
                .multiply(BigDecimal.valueOf(EQUAL_LEVEL_TOLERANCE_BPS))
                .divide(
                        BigDecimal.valueOf(10_000),
                        8,
                        RoundingMode.HALF_UP
                );

        return difference.compareTo(tolerance) <= 0;
    }

    private BigDecimal average(
            BigDecimal first,
            BigDecimal second) {

        return first.add(second).divide(
                BigDecimal.valueOf(2),
                8,
                RoundingMode.HALF_UP
        );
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

        return unique;
    }

    /**
     * Detects whether the latest candle swept an existing
     * liquidity level.
     */
    private SweepResult detectLatestSweep(
            List<MarketPrice> candles,
            List<LiquidityLevel> levels) {

        if (candles.isEmpty()) {
            return null;
        }

        MarketPrice latest =
                candles.get(candles.size() - 1);

        for (LiquidityLevel level : levels) {

            if (!level.secondCandleTime().isBefore(
                    latest.getCandleTime())) {
                continue;
            }

            if (level.type() == LiquidityType.BUY_SIDE
                    && latest.getHigh().compareTo(level.price()) > 0
                    && latest.getClose().compareTo(level.price()) < 0) {

                return new SweepResult(
                        SweepDirection.BEARISH,
                        level.price(),
                        latest.getCandleTime(),
                        "Buy-side liquidity swept and price closed below the level."
                );
            }

            if (level.type() == LiquidityType.SELL_SIDE
                    && latest.getLow().compareTo(level.price()) < 0
                    && latest.getClose().compareTo(level.price()) > 0) {

                return new SweepResult(
                        SweepDirection.BULLISH,
                        level.price(),
                        latest.getCandleTime(),
                        "Sell-side liquidity swept and price closed above the level."
                );
            }
        }

        return new SweepResult(
                SweepDirection.NONE,
                null,
                latest.getCandleTime(),
                "No liquidity sweep detected on the latest candle."
        );
    }

    private String normalizeTimeframe(String timeframe) {

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Timeframe is required."
            );
        }

        String normalized =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!List.of("15M", "1H", "4H", "1D").contains(normalized)) {
            throw new IllegalArgumentException(
                    "Unsupported timeframe. Use 15M, 1H, 4H, or 1D."
            );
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
