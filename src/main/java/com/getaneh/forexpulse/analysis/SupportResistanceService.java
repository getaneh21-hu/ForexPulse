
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

    /*
     * Initial clustering tolerance:
     * 10 basis points = 0.10%.
     *
     * Each cluster is measured from its first price,
     * preventing unlimited chain clustering.
     */
    private static final int LEVEL_TOLERANCE_BPS = 10;

    private static final BigDecimal BASIS_POINTS =
            BigDecimal.valueOf(10_000);

    private static final int PRICE_SCALE = 8;

    private static final Set<String> SUPPORTED_TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

    private final MarketTrendService marketTrendService;

    public SupportResistanceService(
            MarketTrendService marketTrendService) {

        this.marketTrendService = marketTrendService;
    }

    /*
     * Backward-compatible method.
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
     *
     * Reuses the existing completed candles and swing points.
     * Does not recalculate market structure.
     */
    public SupportResistanceResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context is required.");
        }

        MarketTrendService.TrendResult trend = context.trend();

        String normalizedSymbol = normalizeSymbol(trend.symbol());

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
                findNearestSupport(supportLevels, latestPrice);

        PriceLevel nearestResistance =
                findNearestResistance(resistanceLevels, latestPrice);

        return new SupportResistanceResult(
                normalizedSymbol,
                normalizedTimeframe,
                List.copyOf(supportLevels),
                List.copyOf(resistanceLevels),
                nearestSupport,
                nearestResistance,
                trend.candlesAnalyzed(),
                latestPrice,
                trend.latestCandleTime(),
                OffsetDateTime.now()
        );
    }

    /*
     * Builds support from swing lows
     * and resistance from swing highs.
     *
     * Swing points are already detected and classified
     * by MarketTrendService.
     */
    private List<PriceLevel> buildLevels(
            List<MarketTrendService.SwingPoint> swingPoints,
            LevelType levelType) {

        List<BigDecimal> prices = new ArrayList<>();

        String requiredSwingType =
                levelType == LevelType.SUPPORT
                        ? "LOW"
                        : "HIGH";

        for (MarketTrendService.SwingPoint point : swingPoints) {

            if (point == null
                    || point.price() == null
                    || point.price().signum() <= 0
                    || point.type() == null) {
                continue;
            }

            if (requiredSwingType.equalsIgnoreCase(point.type())) {
                prices.add(point.price());
            }
        }

        prices.sort(Comparator.naturalOrder());

        if (prices.isEmpty()) {
            return List.of();
        }

        List<PriceLevel> levels = new ArrayList<>();
        List<BigDecimal> cluster = new ArrayList<>();

        cluster.add(prices.get(0));

        /*
         * Compare each new price with the first price
         * in the current cluster, not the previous price.
         */
        BigDecimal clusterAnchor = prices.get(0);

        for (int i = 1; i < prices.size(); i++) {

            BigDecimal current = prices.get(i);

            if (isWithinTolerance(clusterAnchor, current)) {
                cluster.add(current);
            } else {
                levels.add(createLevel(levelType, cluster));

                cluster = new ArrayList<>();
                cluster.add(current);

                clusterAnchor = current;
            }
        }

        levels.add(createLevel(levelType, cluster));

        return List.copyOf(levels);
    }

    /*
     * Creates a price zone from clustered swing points.
     *
     * Touches represents the number of swing points
     * grouped into this zone.
     */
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

        BigDecimal averagePrice = total.divide(
                BigDecimal.valueOf(prices.size()),
                PRICE_SCALE,
                RoundingMode.HALF_UP
        );

        return new PriceLevel(
                type,
                lowerPrice,
                upperPrice,
                averagePrice,
                prices.size()
        );
    }

    /*
     * Limits the total width of a cluster.
     *
     * Example:
     * 3700, 3703, 3706, 3709
     *
     * The cluster cannot keep expanding simply because
     * each consecutive price is close to the previous one.
     */
    private boolean isWithinTolerance(
            BigDecimal anchor,
            BigDecimal current) {

        if (anchor == null || current == null) {
            return false;
        }

        BigDecimal difference =
                current.subtract(anchor).abs();

        BigDecimal tolerance = anchor
                .abs()
                .multiply(BigDecimal.valueOf(LEVEL_TOLERANCE_BPS))
                .divide(
                        BASIS_POINTS,
                        PRICE_SCALE,
                        RoundingMode.HALF_UP
                );

        return difference.compareTo(tolerance) <= 0;
    }

    /*
     * Finds the nearest support zone.
     *
     * A support zone is relevant when:
     * - It is below the current price, or
     * - The current price is inside the zone.
     *
     * A zone containing the current price has distance zero.
     */
    private PriceLevel findNearestSupport(
            List<PriceLevel> levels,
            BigDecimal latestPrice) {

        if (levels == null || levels.isEmpty()
                || latestPrice == null) {
            return null;
        }

        return levels.stream()
                .filter(level ->
                        level.lowerPrice().compareTo(latestPrice) <= 0)
                .min(Comparator.comparing(
                        level -> supportDistance(level, latestPrice)
                ))
                .orElse(null);
    }

    /*
     * Finds the nearest resistance zone.
     *
     * A resistance zone is relevant when:
     * - It is above the current price, or
     * - The current price is inside the zone.
     *
     * A zone containing the current price has distance zero.
     */
    private PriceLevel findNearestResistance(
            List<PriceLevel> levels,
            BigDecimal latestPrice) {

        if (levels == null || levels.isEmpty()
                || latestPrice == null) {
            return null;
        }

        return levels.stream()
                .filter(level ->
                        level.upperPrice().compareTo(latestPrice) >= 0)
                .min(Comparator.comparing(
                        level -> resistanceDistance(level, latestPrice)
                ))
                .orElse(null);
    }

    private BigDecimal supportDistance(
            PriceLevel level,
            BigDecimal latestPrice) {

        if (level.upperPrice().compareTo(latestPrice) >= 0) {
            return BigDecimal.ZERO;
        }

        return latestPrice.subtract(level.upperPrice());
    }

    private BigDecimal resistanceDistance(
            PriceLevel level,
            BigDecimal latestPrice) {

        if (level.lowerPrice().compareTo(latestPrice) <= 0) {
            return BigDecimal.ZERO;
        }

        return level.lowerPrice().subtract(latestPrice);
    }

    private String normalizeSymbol(String symbol) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        return symbol.trim().toUpperCase(Locale.ROOT);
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
