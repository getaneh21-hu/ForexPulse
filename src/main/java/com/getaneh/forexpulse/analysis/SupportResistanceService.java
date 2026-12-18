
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
import java.util.Optional;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class SupportResistanceService {

    private static final int LEVEL_TOLERANCE_BPS = 10;
    private static final BigDecimal BASIS_POINTS =
            BigDecimal.valueOf(10_000);

    private static final int PRICE_SCALE = 8;
    private static final int MAX_RESPONSE_LEVELS = 5;

    private static final Set<String> SUPPORTED_TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

    private final MarketTrendService marketTrendService;

    public SupportResistanceService(
            MarketTrendService marketTrendService) {
        this.marketTrendService = marketTrendService;
    }

    public SupportResistanceResult analyze(
            String symbol,
            String timeframe) {

        MarketTrendService.MarketAnalysisContext context =
                marketTrendService.analyzeContext(symbol, timeframe);

        return analyze(context);
    }

    public SupportResistanceResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        validateContext(context);

        MarketTrendService.TrendResult trend = context.trend();

        String normalizedSymbol = normalizeSymbol(trend.symbol());
        String normalizedTimeframe =
                normalizeTimeframe(trend.timeframe());

        List<MarketTrendService.SwingPoint> swingPoints =
                context.allSwingPoints() == null
                        ? List.of()
                        : context.allSwingPoints();

        List<PriceLevel> allSupportLevels =
                buildLevels(swingPoints, LevelType.SUPPORT);

        List<PriceLevel> allResistanceLevels =
                buildLevels(swingPoints, LevelType.RESISTANCE);

        BigDecimal latestPrice = trend.latestClose();

        PriceLevel nearestSupport =
                findNearestSupport(allSupportLevels, latestPrice);

        PriceLevel nearestResistance =
                findNearestResistance(allResistanceLevels, latestPrice);

        PriceLevel nearestResistanceBelowPrice =
                findNearestResistanceBelowPrice(
                        allResistanceLevels,
                        latestPrice
                );

        PriceLevel nearestSupportAbovePrice =
                findNearestSupportAbovePrice(
                        allSupportLevels,
                        latestPrice
                );

        List<PriceLevel> responseSupportLevels =
                findNearestSupports(allSupportLevels, latestPrice);

        List<PriceLevel> responseResistanceLevels =
                findNearestResistances(allResistanceLevels, latestPrice);

        return new SupportResistanceResult(
                normalizedSymbol,
                normalizedTimeframe,
                responseSupportLevels,
                responseResistanceLevels,
                nearestSupport,
                nearestResistance,
                nearestResistanceBelowPrice,
                nearestSupportAbovePrice,
                trend.candlesAnalyzed(),
                latestPrice,
                trend.latestCandleTime(),
                OffsetDateTime.now()
        );
    }

    /**
     * Detects confirmed support/resistance role reversals.
     *
     * Bullish:
     * 1. Candle closes above resistance.
     * 2. A later candle retests the broken resistance zone.
     * 3. The retest candle closes above the zone.
     *
     * Bearish:
     * 1. Candle closes below support.
     * 2. A later candle retests the broken support zone.
     * 3. The retest candle closes below the zone.
     *
     * Uses all swing levels, including levels already broken
     * by the latest market price.
     */
    public RoleReversalResult analyzeRoleReversals(
            MarketTrendService.MarketAnalysisContext context,
            SupportResistanceResult supportResistance) {

        validateContext(context);

        if (supportResistance == null) {
            throw new IllegalArgumentException(
                    "Support/resistance analysis is required."
            );
        }

        List<MarketPrice> candles = chronologicalCandles(context);

        if (candles.size() < 3) {
            return emptyRoleReversalResult(
                    supportResistance.symbol(),
                    supportResistance.timeframe()
            );
        }

        List<MarketTrendService.SwingPoint> allSwingPoints =
                context.allSwingPoints() == null
                        ? List.of()
                        : context.allSwingPoints();

        // Include every level derived from all swing points.
        List<PriceLevel> allResistanceLevels = new ArrayList<>(
                buildLevels(allSwingPoints, LevelType.RESISTANCE)
        );

        List<PriceLevel> allSupportLevels = new ArrayList<>(
                buildLevels(allSwingPoints, LevelType.SUPPORT)
        );

        // Also include explicitly supplied resistance levels.
        if (supportResistance.resistanceLevels() != null) {
            for (PriceLevel level : supportResistance.resistanceLevels()) {
                if (level != null && !allResistanceLevels.contains(level)) {
                    allResistanceLevels.add(level);
                }
            }
        }

        // Also include explicitly supplied support levels.
        if (supportResistance.supportLevels() != null) {
            for (PriceLevel level : supportResistance.supportLevels()) {
                if (level != null && !allSupportLevels.contains(level)) {
                    allSupportLevels.add(level);
                }
            }
        }

        List<RoleReversal> reversals = new ArrayList<>();

        for (PriceLevel resistance : allResistanceLevels) {
            detectBullishRoleReversal(candles, resistance)
                    .ifPresent(reversals::add);
        }

        for (PriceLevel support : allSupportLevels) {
            detectBearishRoleReversal(candles, support)
                    .ifPresent(reversals::add);
        }

        reversals.sort(
                Comparator.comparing(RoleReversal::confirmationTime)
                        .reversed()
        );

        return new RoleReversalResult(
                supportResistance.symbol(),
                supportResistance.timeframe(),
                List.copyOf(reversals),
                OffsetDateTime.now()
        );
    }

    private Optional<RoleReversal> detectBullishRoleReversal(
            List<MarketPrice> candles,
            PriceLevel resistance) {

        BigDecimal boundary = resistance.upperPrice();

        if (!isPositive(boundary)) {
            return Optional.empty();
        }

        for (int breakoutIndex = candles.size() - 2;
             breakoutIndex >= 0;
             breakoutIndex--) {

            MarketPrice breakout = candles.get(breakoutIndex);

            if (breakout.getClose().compareTo(boundary) <= 0) {
                continue;
            }

            for (int retestIndex = breakoutIndex + 1;
                 retestIndex < candles.size();
                 retestIndex++) {

                MarketPrice retest = candles.get(retestIndex);

                boolean touchedZone =
                        retest.getLow().compareTo(boundary) <= 0;

                boolean heldAboveZone =
                        retest.getClose().compareTo(boundary) > 0;

                if (touchedZone && heldAboveZone) {

                    BigDecimal latestClose =
                            candles.get(candles.size() - 1).getClose();

                    if (latestClose.compareTo(boundary) <= 0) {
                        return Optional.empty();
                    }

                    return Optional.of(
                            new RoleReversal(
                                    RoleReversalDirection.RESISTANCE_TO_SUPPORT,
                                    resistance,
                                    breakout.getCandleTime(),
                                    retest.getCandleTime(),
                                    retest.getCandleTime(),
                                    "Resistance was broken by a candle close, "
                                            + "then retested and held as support."
                            )
                    );
                }
            }
        }

        return Optional.empty();
    }

    private Optional<RoleReversal> detectBearishRoleReversal(
            List<MarketPrice> candles,
            PriceLevel support) {

        BigDecimal boundary = support.lowerPrice();

        if (!isPositive(boundary)) {
            return Optional.empty();
        }

        for (int breakoutIndex = candles.size() - 2;
             breakoutIndex >= 0;
             breakoutIndex--) {

            MarketPrice breakout = candles.get(breakoutIndex);

            if (breakout.getClose().compareTo(boundary) >= 0) {
                continue;
            }

            for (int retestIndex = breakoutIndex + 1;
                 retestIndex < candles.size();
                 retestIndex++) {

                MarketPrice retest = candles.get(retestIndex);

                boolean touchedZone =
                        retest.getHigh().compareTo(boundary) >= 0;

                boolean heldBelowZone =
                        retest.getClose().compareTo(boundary) < 0;

                if (touchedZone && heldBelowZone) {

                    BigDecimal latestClose =
                            candles.get(candles.size() - 1).getClose();

                    if (latestClose.compareTo(boundary) >= 0) {
                        return Optional.empty();
                    }

                    return Optional.of(
                            new RoleReversal(
                                    RoleReversalDirection.SUPPORT_TO_RESISTANCE,
                                    support,
                                    breakout.getCandleTime(),
                                    retest.getCandleTime(),
                                    retest.getCandleTime(),
                                    "Support was broken by a candle close, "
                                            + "then retested and held as resistance."
                            )
                    );
                }
            }
        }

        return Optional.empty();
    }

    private List<MarketPrice> chronologicalCandles(
            MarketTrendService.MarketAnalysisContext context) {

        if (context.candlesNewestFirst() == null) {
            return List.of();
        }

        return context.candlesNewestFirst().stream()
                .filter(this::hasValidOhlc)
                .sorted(Comparator.comparing(
                        MarketPrice::getCandleTime
                ))
                .toList();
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

    private RoleReversalResult emptyRoleReversalResult(
            String symbol,
            String timeframe) {

        return new RoleReversalResult(
                symbol,
                timeframe,
                List.of(),
                OffsetDateTime.now()
        );
    }

    private void validateContext(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context is required."
            );
        }
    }

    private List<PriceLevel> buildLevels(
            List<MarketTrendService.SwingPoint> swingPoints,
            LevelType levelType) {

        List<BigDecimal> prices = new ArrayList<>();

        String requiredSwingType =
                levelType == LevelType.SUPPORT ? "LOW" : "HIGH";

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

    private boolean isWithinTolerance(
            BigDecimal anchor,
            BigDecimal current) {

        if (anchor == null || current == null) {
            return false;
        }

        BigDecimal difference =
                current.subtract(anchor).abs();

        BigDecimal tolerance = anchor.abs()
                .multiply(BigDecimal.valueOf(LEVEL_TOLERANCE_BPS))
                .divide(
                        BASIS_POINTS,
                        PRICE_SCALE,
                        RoundingMode.HALF_UP
                );

        return difference.compareTo(tolerance) <= 0;
    }

    private List<PriceLevel> findNearestSupports(
            List<PriceLevel> levels,
            BigDecimal latestPrice) {

        if (levels == null || levels.isEmpty()
                || latestPrice == null) {
            return List.of();
        }

        return levels.stream()
                .filter(level ->
                        level.lowerPrice().compareTo(latestPrice) <= 0)
                .sorted(Comparator.comparing(
                        level -> supportDistance(level, latestPrice)))
                .limit(MAX_RESPONSE_LEVELS)
                .toList();
    }

    private List<PriceLevel> findNearestResistances(
            List<PriceLevel> levels,
            BigDecimal latestPrice) {

        if (levels == null || levels.isEmpty()
                || latestPrice == null) {
            return List.of();
        }

        return levels.stream()
                .filter(level ->
                        level.upperPrice().compareTo(latestPrice) >= 0)
                .sorted(Comparator.comparing(
                        level -> resistanceDistance(level, latestPrice)))
                .limit(MAX_RESPONSE_LEVELS)
                .toList();
    }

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
                        level -> supportDistance(level, latestPrice)))
                .orElse(null);
    }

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
                        level -> resistanceDistance(level, latestPrice)))
                .orElse(null);
    }

    private PriceLevel findNearestResistanceBelowPrice(
            List<PriceLevel> levels,
            BigDecimal latestPrice) {

        if (levels == null || levels.isEmpty()
                || latestPrice == null) {
            return null;
        }

        return levels.stream()
                .filter(level ->
                        level.upperPrice().compareTo(latestPrice) < 0)
                .min(Comparator.comparing(
                        level -> latestPrice.subtract(level.upperPrice())))
                .orElse(null);
    }

    private PriceLevel findNearestSupportAbovePrice(
            List<PriceLevel> levels,
            BigDecimal latestPrice) {

        if (levels == null || levels.isEmpty()
                || latestPrice == null) {
            return null;
        }

        return levels.stream()
                .filter(level ->
                        level.lowerPrice().compareTo(latestPrice) > 0)
                .min(Comparator.comparing(
                        level -> level.lowerPrice().subtract(latestPrice)))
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

    private boolean isPositive(BigDecimal value) {
        return value != null && value.signum() > 0;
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

    public enum LevelType {
        SUPPORT,
        RESISTANCE
    }

    public enum RoleReversalDirection {
        RESISTANCE_TO_SUPPORT,
        SUPPORT_TO_RESISTANCE
    }

    public record PriceLevel(
            LevelType type,
            BigDecimal lowerPrice,
            BigDecimal upperPrice,
            BigDecimal averagePrice,
            int touches
    ) {}

    public record RoleReversal(
            RoleReversalDirection direction,
            PriceLevel level,
            OffsetDateTime breakoutTime,
            OffsetDateTime retestTime,
            OffsetDateTime confirmationTime,
            String reason
    ) {}

    public record RoleReversalResult(
            String symbol,
            String timeframe,
            List<RoleReversal> reversals,
            OffsetDateTime analyzedAt
    ) {}

    public record SupportResistanceResult(
            String symbol,
            String timeframe,
            List<PriceLevel> supportLevels,
            List<PriceLevel> resistanceLevels,
            PriceLevel nearestSupport,
            PriceLevel nearestResistance,
            PriceLevel nearestResistanceBelowPrice,
            PriceLevel nearestSupportAbovePrice,
            int candlesAnalyzed,
            BigDecimal latestClose,
            OffsetDateTime latestCandleTime,
            OffsetDateTime analyzedAt
    ) {}
}
