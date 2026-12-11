
package com.getaneh.forexpulse.analysis;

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
public class SupportResistanceService {

    private static final int LEVEL_TOLERANCE_BPS = 10;

    private static final Set<String> SUPPORTED_TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

    private final MarketTrendService marketTrendService;

    public SupportResistanceService(
            MarketTrendService marketTrendService) {

        this.marketTrendService = marketTrendService;
    }

    /*
     * Backward-compatible method.
     * Existing callers can continue using analyze(symbol, timeframe).
     */
    public SupportResistanceResult analyze(
            String symbol,
            String timeframe) {

        MarketTrendService.MarketAnalysisContext context =
                marketTrendService.analyzeContext(
                        symbol,
                        timeframe
                );

        return analyze(context);
    }

    /*
     * Shared-context method.
     * Reuses the existing trend and swing points.
     * Does not fetch candles or recalculate market structure.
     */
    public SupportResistanceResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context is required.");
        }

        MarketTrendService.TrendResult trend = context.trend();

        String normalizedSymbol =
                trend.symbol().trim().toUpperCase(Locale.ROOT);

        String normalizedTimeframe =
                normalizeTimeframe(trend.timeframe());

        List<MarketTrendService.SwingPoint> swingPoints =
                trend.swingPoints() == null
                        ? List.of()
                        : trend.swingPoints();

        List<PriceLevel> supportLevels =
                buildLevels(swingPoints, LevelType.SUPPORT);

        List<PriceLevel> resistanceLevels =
                buildLevels(swingPoints, LevelType.RESISTANCE);

        BigDecimal latestPrice = trend.latestClose();

        PriceLevel nearestSupport =
                findNearestBelow(supportLevels, latestPrice);

        PriceLevel nearestResistance =
                findNearestAbove(resistanceLevels, latestPrice);

        return new SupportResistanceResult(
                normalizedSymbol,
                normalizedTimeframe,
                List.copyOf(supportLevels),
                List.copyOf(resistanceLevels),
                nearestSupport,
                nearestResistance,
                trend.candlesAnalyzed(),
                trend.latestClose(),
                trend.latestCandleTime(),
                OffsetDateTime.now()
        );
    }

    /**
     * Builds support from swing lows and resistance from swing highs.
     * Nearby swing prices are grouped into one price zone.
     */
    private List<PriceLevel> buildLevels(
            List<MarketTrendService.SwingPoint> swingPoints,
            LevelType levelType) {

        List<BigDecimal> prices = new ArrayList<>();

        String requiredSwingType =
                levelType == LevelType.SUPPORT ? "LOW" : "HIGH";

        for (MarketTrendService.SwingPoint point : swingPoints) {

            if (requiredSwingType.equals(point.type())
                    && point.price() != null) {

                prices.add(point.price());
            }
        }

        prices.sort(Comparator.naturalOrder());

        List<PriceLevel> levels = new ArrayList<>();

        if (prices.isEmpty()) {
            return levels;
        }

        List<BigDecimal> cluster = new ArrayList<>();
        cluster.add(prices.get(0));

        for (int i = 1; i < prices.size(); i++) {

            BigDecimal current = prices.get(i);
            BigDecimal previous = cluster.get(cluster.size() - 1);

            if (isWithinTolerance(previous, current)) {
                cluster.add(current);
            } else {
                levels.add(createLevel(levelType, cluster));

                cluster = new ArrayList<>();
                cluster.add(current);
            }
        }

        levels.add(createLevel(levelType, cluster));

        return levels;
    }

    private PriceLevel createLevel(
            LevelType type,
            List<BigDecimal> prices) {

        BigDecimal lowerPrice = prices.stream()
                .min(Comparator.naturalOrder())
                .orElseThrow();

        BigDecimal upperPrice = prices.stream()
                .max(Comparator.naturalOrder())
                .orElseThrow();

        BigDecimal total = prices.stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal average = total.divide(
                BigDecimal.valueOf(prices.size()),
                8,
                RoundingMode.HALF_UP
        );

        return new PriceLevel(
                type,
                lowerPrice,
                upperPrice,
                average,
                prices.size()
        );
    }

    private boolean isWithinTolerance(
            BigDecimal first,
            BigDecimal second) {

        BigDecimal difference =
                second.subtract(first).abs();

        BigDecimal reference =
                first.abs().max(second.abs());

        if (reference.compareTo(BigDecimal.ZERO) == 0) {
            return difference.compareTo(BigDecimal.ZERO) == 0;
        }

        BigDecimal tolerance = reference
                .multiply(BigDecimal.valueOf(LEVEL_TOLERANCE_BPS))
                .divide(
                        BigDecimal.valueOf(10_000),
                        8,
                        RoundingMode.HALF_UP
                );

        return difference.compareTo(tolerance) <= 0;
    }

    /**
     * Finds the closest support zone below the latest price.
     */
    private PriceLevel findNearestBelow(
            List<PriceLevel> levels,
            BigDecimal latestPrice) {

        if (latestPrice == null) {
            return null;
        }

        return levels.stream()
                .filter(level ->
                        level.upperPrice().compareTo(latestPrice) < 0)
                .max(Comparator.comparing(PriceLevel::upperPrice))
                .orElse(null);
    }

    /**
     * Finds the closest resistance zone above the latest price.
     */
    private PriceLevel findNearestAbove(
            List<PriceLevel> levels,
            BigDecimal latestPrice) {

        if (latestPrice == null) {
            return null;
        }

        return levels.stream()
                .filter(level ->
                        level.lowerPrice().compareTo(latestPrice) > 0)
                .min(Comparator.comparing(PriceLevel::lowerPrice))
                .orElse(null);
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

    public enum LevelType {
        SUPPORT,
        RESISTANCE
    }

    public record PriceLevel(
            LevelType type,
            BigDecimal lowerPrice,
            BigDecimal upperPrice,
            BigDecimal averagePrice,
            int touches
    ) {}

    public record SupportResistanceResult(
            String symbol,
            String timeframe,
            List<PriceLevel> supportLevels,
            List<PriceLevel> resistanceLevels,
            PriceLevel nearestSupport,
            PriceLevel nearestResistance,
            int candlesAnalyzed,
            BigDecimal latestClose,
            OffsetDateTime latestCandleTime,
            OffsetDateTime analyzedAt
    ) {}
}
