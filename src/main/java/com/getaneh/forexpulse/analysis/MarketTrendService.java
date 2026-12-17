
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.exception.ResourceNotFoundException;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class MarketTrendService {

    private static final int MAX_CANDLES = 500;
    private static final int SWING_LOOKBACK = 2;
    private static final int MAX_RESPONSE_SWING_POINTS = 10;

    private static final BigDecimal SWING_TOLERANCE_PERCENT =
            new BigDecimal("0.05");

    private static final BigDecimal ONE_HUNDRED =
            new BigDecimal("100");

    private static final ZoneId MARKET_ZONE =
            ZoneId.of("America/New_York");

    private static final LocalTime DAILY_SESSION_START =
            LocalTime.of(17, 0);

    private static final Set<String> SUPPORTED_TIMEFRAMES =
            Set.of("15M", "1H", "4H", "1D");

    private final InstrumentRepository instrumentRepository;
    private final MarketPriceRepository marketPriceRepository;

    public MarketTrendService(
            InstrumentRepository instrumentRepository,
            MarketPriceRepository marketPriceRepository) {

        this.instrumentRepository = instrumentRepository;
        this.marketPriceRepository = marketPriceRepository;
    }

    /*
     * Backward-compatible method.
     */
    public TrendResult analyze(String symbol, String timeframe) {
        return analyzeContext(symbol, timeframe).trend();
    }

    /*
     * Main shared-analysis method.
     *
     * All completed candles are used for calculations.
     * Only the latest 10 swing points are returned.
     *
     * Candle order: newest first.
     */
    public MarketAnalysisContext analyzeContext(
            String symbol,
            String timeframe) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Timeframe is required.");
        }

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!SUPPORTED_TIMEFRAMES.contains(normalizedTimeframe)) {
            throw new IllegalArgumentException(
                    "Unsupported timeframe. Use 15M, 1H, 4H, or 1D.");
        }

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Instrument not found: " + normalizedSymbol));

        OffsetDateTime completedBefore =
                calculateCompletedBefore(normalizedTimeframe);

        List<MarketPrice> allCandles =
                marketPriceRepository.findCompletedCandles(
                        instrument,
                        normalizedTimeframe,
                        completedBefore,
                        PageRequest.of(0, MAX_CANDLES)
                );

        List<MarketPrice> candles = allCandles.stream()
                .filter(candle ->
                        isForecastingDay(candle.getCandleTime()))
                .toList();

        if (candles.size() < (SWING_LOOKBACK * 2) + 1) {
            throw new IllegalArgumentException(
                    "At least 5 completed weekday candles are required "
                            + "for swing detection. Available: "
                            + candles.size());
        }

        // Full swing history is used internally for calculations.
        List<SwingPoint> swingPoints =
                detectSwingPoints(candles);

        List<SwingPoint> highs = swingPoints.stream()
                .filter(point -> "HIGH".equals(point.type()))
                .toList();

        List<SwingPoint> lows = swingPoints.stream()
                .filter(point -> "LOW".equals(point.type()))
                .toList();

        BigDecimal latestClose = candles.get(0).getClose();

        String breakOfStructure =
                detectBreakOfStructure(candles, highs, lows);

        String swingStructure =
                determineSwingStructure(highs, lows);

        String direction =
                determineDirection(swingStructure, breakOfStructure);

        SwingPoint latestHigh =
                highs.isEmpty() ? null : highs.get(highs.size() - 1);

        SwingPoint latestLow =
                lows.isEmpty() ? null : lows.get(lows.size() - 1);

        // Limit only the API response, not the analysis.
        int responseStartIndex = Math.max(
                0,
                swingPoints.size() - MAX_RESPONSE_SWING_POINTS
        );

        List<SwingPoint> responseSwingPoints =
                List.copyOf(swingPoints.subList(
                        responseStartIndex,
                        swingPoints.size()
                ));

        TrendResult trend = new TrendResult(
                instrument.getSymbol(),
                normalizedTimeframe,
                direction,
                swingStructure,
                breakOfStructure,
                latestHigh,
                latestLow,
                responseSwingPoints,
                latestClose,
                candles.get(0).getCandleTime(),
                candles.size(),
                OffsetDateTime.now()
        );

        return new MarketAnalysisContext(
                trend,
                candles
        );
    }

    private List<SwingPoint> detectSwingPoints(
            List<MarketPrice> candles) {

        List<SwingCandidate> candidates = new ArrayList<>();

        // Input candles are newest first.
        for (int i = candles.size() - SWING_LOOKBACK - 1;
             i >= SWING_LOOKBACK;
             i--) {

            MarketPrice current = candles.get(i);

            boolean isSwingHigh = true;
            boolean isSwingLow = true;

            for (int offset = 1;
                 offset <= SWING_LOOKBACK;
                 offset++) {

                MarketPrice newer = candles.get(i - offset);
                MarketPrice older = candles.get(i + offset);

                if (current.getHigh().compareTo(newer.getHigh()) <= 0
                        || current.getHigh().compareTo(older.getHigh()) <= 0) {
                    isSwingHigh = false;
                }

                if (current.getLow().compareTo(newer.getLow()) >= 0
                        || current.getLow().compareTo(older.getLow()) >= 0) {
                    isSwingLow = false;
                }
            }

            // Ignore ambiguous candles that qualify as both.
            if (isSwingHigh && isSwingLow) {
                continue;
            }

            if (isSwingHigh) {
                candidates.add(new SwingCandidate(
                        "HIGH",
                        current.getHigh(),
                        current.getCandleTime()
                ));
            }

            if (isSwingLow) {
                candidates.add(new SwingCandidate(
                        "LOW",
                        current.getLow(),
                        current.getCandleTime()
                ));
            }
        }

        candidates.sort(
                Comparator.comparing(SwingCandidate::candleTime)
        );

        return classifySwingCandidates(
                normalizeSwingCandidates(candidates)
        );
    }

    private List<SwingCandidate> normalizeSwingCandidates(
            List<SwingCandidate> candidates) {

        List<SwingCandidate> normalized = new ArrayList<>();

        for (SwingCandidate candidate : candidates) {

            if (normalized.isEmpty()) {
                normalized.add(candidate);
                continue;
            }

            int lastIndex = normalized.size() - 1;

            SwingCandidate previous =
                    normalized.get(lastIndex);

            if (!previous.type().equals(candidate.type())) {
                normalized.add(candidate);
                continue;
            }

            int comparison =
                    candidate.price().compareTo(previous.price());

            boolean moreExtreme =
                    "HIGH".equals(candidate.type())
                            ? comparison > 0
                            : comparison < 0;

            if (moreExtreme) {
                normalized.set(lastIndex, candidate);
            }
        }

        return normalized;
    }

    private List<SwingPoint> classifySwingCandidates(
            List<SwingCandidate> candidates) {

        List<SwingPoint> points = new ArrayList<>();

        SwingPoint previousHigh = null;
        SwingPoint previousLow = null;

        for (SwingCandidate candidate : candidates) {

            if ("HIGH".equals(candidate.type())) {

                String classification =
                        previousHigh == null
                                ? "FIRST_HIGH"
                                : switch (compareWithTolerance(
                                        candidate.price(),
                                        previousHigh.price())) {
                                    case 1 -> "HH";
                                    case -1 -> "LH";
                                    default -> "EQUAL_HIGH";
                                };

                SwingPoint point = new SwingPoint(
                        "HIGH",
                        classification,
                        candidate.price(),
                        candidate.candleTime()
                );

                points.add(point);
                previousHigh = point;

            } else {

                String classification =
                        previousLow == null
                                ? "FIRST_LOW"
                                : switch (compareWithTolerance(
                                        candidate.price(),
                                        previousLow.price())) {
                                    case 1 -> "HL";
                                    case -1 -> "LL";
                                    default -> "EQUAL_LOW";
                                };

                SwingPoint point = new SwingPoint(
                        "LOW",
                        classification,
                        candidate.price(),
                        candidate.candleTime()
                );

                points.add(point);
                previousLow = point;
            }
        }

        return List.copyOf(points);
    }

    private int compareWithTolerance(
            BigDecimal current,
            BigDecimal previous) {

        BigDecimal difference =
                current.subtract(previous).abs();

        BigDecimal allowedDifference =
                previous.abs()
                        .multiply(SWING_TOLERANCE_PERCENT)
                        .divide(ONE_HUNDRED, 12, RoundingMode.HALF_UP);

        if (difference.compareTo(allowedDifference) <= 0) {
            return 0;
        }

        return current.compareTo(previous) > 0 ? 1 : -1;
    }

    private String determineSwingStructure(
            List<SwingPoint> highs,
            List<SwingPoint> lows) {

        if (highs.size() < 2 || lows.size() < 2) {
            return "INSUFFICIENT_SWINGS";
        }

        SwingPoint latestHigh = highs.get(highs.size() - 1);
        SwingPoint latestLow = lows.get(lows.size() - 1);

        String high = latestHigh.classification();
        String low = latestLow.classification();

        if ("HH".equals(high) && "HL".equals(low)) {
            return "HIGHER_HIGH_HIGHER_LOW";
        }

        if ("LH".equals(high) && "LL".equals(low)) {
            return "LOWER_HIGH_LOWER_LOW";
        }

        if ("HH".equals(high) && "LL".equals(low)) {
            return "HIGHER_HIGH_LOWER_LOW";
        }

        if ("LH".equals(high) && "HL".equals(low)) {
            return "LOWER_HIGH_HIGHER_LOW";
        }

        return "MIXED_OR_EQUAL_STRUCTURE";
    }

    private String determineDirection(
            String swingStructure,
            String breakOfStructure) {

        if ("BULLISH_BOS".equals(breakOfStructure)) {
            return "BULLISH";
        }

        if ("BEARISH_BOS".equals(breakOfStructure)) {
            return "BEARISH";
        }

        if ("HIGHER_HIGH_HIGHER_LOW".equals(swingStructure)) {
            return "BULLISH";
        }

        if ("LOWER_HIGH_LOWER_LOW".equals(swingStructure)) {
            return "BEARISH";
        }

        return "NEUTRAL";
    }

    /*
     * Detects actual BOS events chronologically.
     *
     * A swing must first be confirmed by SWING_LOOKBACK
     * newer completed candles.
     *
     * Bullish BOS:
     * Previous close <= swing high
     * Current close > swing high
     *
     * Bearish BOS:
     * Previous close >= swing low
     * Current close < swing low
     *
     * Wick-only breaks are not BOS.
     * A break that happened before swing confirmation
     * is not counted.
     */
    private String detectBreakOfStructure(
            List<MarketPrice> candlesNewestFirst,
            List<SwingPoint> highs,
            List<SwingPoint> lows) {

        if (candlesNewestFirst == null
                || candlesNewestFirst.size() < 2
                || (highs.isEmpty() && lows.isEmpty())) {
            return "NONE";
        }

        List<MarketPrice> chronologicalCandles =
                new ArrayList<>(candlesNewestFirst);

        chronologicalCandles.sort(
                Comparator.comparing(MarketPrice::getCandleTime)
        );

        Map<Instant, Integer> candleIndexes = new HashMap<>();

        for (int i = 0; i < chronologicalCandles.size(); i++) {

            candleIndexes.put(
                    chronologicalCandles.get(i)
                            .getCandleTime()
                            .toInstant(),
                    i
            );
        }

        BosEvent latestEvent = null;
        boolean conflictingEvents = false;

        for (SwingPoint swingHigh : highs) {

            BosEvent event = findBreakEvent(
                    chronologicalCandles,
                    candleIndexes,
                    swingHigh,
                    "HIGH"
            );

            if (event != null) {

                if (latestEvent == null
                        || event.candleIndex() > latestEvent.candleIndex()) {

                    latestEvent = event;
                    conflictingEvents = false;

                } else if (event.candleIndex()
                        == latestEvent.candleIndex()
                        && !event.direction().equals(
                                latestEvent.direction())) {

                    conflictingEvents = true;
                }
            }
        }

        for (SwingPoint swingLow : lows) {

            BosEvent event = findBreakEvent(
                    chronologicalCandles,
                    candleIndexes,
                    swingLow,
                    "LOW"
            );

            if (event != null) {

                if (latestEvent == null
                        || event.candleIndex() > latestEvent.candleIndex()) {

                    latestEvent = event;
                    conflictingEvents = false;

                } else if (event.candleIndex()
                        == latestEvent.candleIndex()
                        && !event.direction().equals(
                                latestEvent.direction())) {

                    conflictingEvents = true;
                }
            }
        }

        if (latestEvent == null || conflictingEvents) {
            return "NONE";
        }

        return latestEvent.direction();
    }

    /*
     * Finds the first valid body-close crossing
     * after the swing has been confirmed.
     */
    private BosEvent findBreakEvent(
            List<MarketPrice> chronologicalCandles,
            Map<Instant, Integer> candleIndexes,
            SwingPoint swing,
            String swingType) {

        if (swing == null
                || swing.price() == null
                || swing.candleTime() == null) {
            return null;
        }

        Integer swingIndex = candleIndexes.get(
                swing.candleTime().toInstant()
        );

        if (swingIndex == null) {
            return null;
        }

        // The swing becomes confirmed after two newer candles.
        int confirmationIndex =
                swingIndex + SWING_LOOKBACK;

        if (confirmationIndex >= chronologicalCandles.size()) {
            return null;
        }

        // Only candles after confirmation can break this swing.
        for (int i = confirmationIndex + 1;
             i < chronologicalCandles.size();
             i++) {

            BigDecimal previousClose =
                    chronologicalCandles.get(i - 1).getClose();

            BigDecimal currentClose =
                    chronologicalCandles.get(i).getClose();

            if (previousClose == null || currentClose == null) {
                continue;
            }

            if ("HIGH".equals(swingType)) {

                boolean crossedAbove =
                        previousClose.compareTo(swing.price()) <= 0
                                && currentClose.compareTo(swing.price()) > 0;

                if (crossedAbove) {
                    return new BosEvent(
                            "BULLISH_BOS",
                            i
                    );
                }

            } else {

                boolean crossedBelow =
                        previousClose.compareTo(swing.price()) >= 0
                                && currentClose.compareTo(swing.price()) < 0;

                if (crossedBelow) {
                    return new BosEvent(
                            "BEARISH_BOS",
                            i
                    );
                }
            }
        }

        return null;
    }

    private OffsetDateTime calculateCompletedBefore(String timeframe) {

        ZonedDateTime nowNY =
                OffsetDateTime.now().atZoneSameInstant(MARKET_ZONE);

        if ("1D".equals(timeframe)) {

            ZonedDateTime latestSessionBoundary =
                    nowNY.toLocalTime().compareTo(DAILY_SESSION_START) >= 0
                            ? nowNY.toLocalDate()
                                    .atTime(DAILY_SESSION_START)
                                    .atZone(MARKET_ZONE)
                            : nowNY.toLocalDate()
                                    .minusDays(1)
                                    .atTime(DAILY_SESSION_START)
                                    .atZone(MARKET_ZONE);

            return latestSessionBoundary
                    .minusDays(1)
                    .toOffsetDateTime();
        }

        Duration duration = switch (timeframe) {
            case "15M" -> Duration.ofMinutes(15);
            case "1H" -> Duration.ofHours(1);
            case "4H" -> Duration.ofHours(4);
            default -> throw new IllegalArgumentException(
                    "Unsupported timeframe: " + timeframe);
        };

        return OffsetDateTime.now().minus(duration);
    }

    private boolean isForecastingDay(OffsetDateTime candleTime) {

        if (candleTime == null) {
            return false;
        }

        DayOfWeek day = candleTime
                .atZoneSameInstant(MARKET_ZONE)
                .getDayOfWeek();

        return day != DayOfWeek.SATURDAY
                && day != DayOfWeek.SUNDAY;
    }

    private record SwingCandidate(
            String type,
            BigDecimal price,
            OffsetDateTime candleTime
    ) {}

    private record BosEvent(
            String direction,
            int candleIndex
    ) {}

    public record SwingPoint(
            String type,
            String classification,
            BigDecimal price,
            OffsetDateTime candleTime
    ) {}

    /*
     * Shared result for all price-action services.
     *
     * candlesNewestFirst contains the same completed weekday
     * candles used by MarketTrendService.
     */
    public record MarketAnalysisContext(
            TrendResult trend,
            List<MarketPrice> candlesNewestFirst
    ) {
        public MarketAnalysisContext {
            if (trend == null) {
                throw new IllegalArgumentException(
                        "Trend result is required.");
            }

            candlesNewestFirst =
                    List.copyOf(candlesNewestFirst);
        }
    }

    public record TrendResult(
            String symbol,
            String timeframe,
            String direction,
            String structure,
            String breakOfStructure,
            SwingPoint latestSwingHigh,
            SwingPoint latestSwingLow,
            List<SwingPoint> swingPoints,
            BigDecimal latestClose,
            OffsetDateTime latestCandleTime,
            int candlesAnalyzed,
            OffsetDateTime analyzedAt
    ) {}
}
