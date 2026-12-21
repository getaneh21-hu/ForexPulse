
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.exception.ResourceNotFoundException;
import com.getaneh.forexpulse.marketdata.MarketSessionService;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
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
    private final MarketSessionService marketSessionService;

    public MarketTrendService(
            InstrumentRepository instrumentRepository,
            MarketPriceRepository marketPriceRepository,
            MarketSessionService marketSessionService) {

        this.instrumentRepository = instrumentRepository;
        this.marketPriceRepository = marketPriceRepository;
        this.marketSessionService = marketSessionService;
    }

    public TrendResult analyze(String symbol, String timeframe) {
        return analyzeContext(symbol, timeframe).trend();
    }

    public MarketAnalysisContext analyzeContext(
            String symbol,
            String timeframe) {

        String normalizedSymbol = normalizeSymbol(symbol);
        String normalizedTimeframe = normalizeTimeframe(timeframe);

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Instrument not found: " + normalizedSymbol
                ));

        OffsetDateTime completedBefore =
                calculateCompletedBefore(normalizedTimeframe);

        List<MarketPrice> retrievedCandles =
                marketPriceRepository.findCompletedCandles(
                        instrument,
                        normalizedTimeframe,
                        completedBefore,
                        PageRequest.of(0, MAX_CANDLES)
                );

        if (retrievedCandles == null || retrievedCandles.isEmpty()) {
            throw new IllegalArgumentException(
                    "No completed candles are available for "
                            + normalizedSymbol + " "
                            + normalizedTimeframe + "."
            );
        }

        /*
         * Normalize candle ordering explicitly.
         * All internal analysis uses newest-first candles.
         *
         * Only valid OHLC candles belonging to an actual
         * market session are retained.
         */
        List<MarketPrice> candles = new ArrayList<>(
                retrievedCandles
        );

        candles.removeIf(candle ->
                !hasValidOhlc(candle)
                        || !isValidMarketSessionCandle(
                                candle,
                                normalizedTimeframe
                        )
        );

        candles.sort(
                Comparator.comparing(MarketPrice::getCandleTime)
                        .reversed()
        );

        if (candles.size() < (SWING_LOOKBACK * 2) + 1) {
            throw new IllegalArgumentException(
                    "At least 5 valid completed market-session candles "
                            + "are required for swing detection. Available: "
                            + candles.size()
            );
        }

        /*
         * Swing detection and BOS use the same normalized candles.
         */
        List<SwingPoint> allSwingPoints =
                detectSwingPoints(candles);

        List<SwingPoint> highs = allSwingPoints.stream()
                .filter(point -> "HIGH".equals(point.type()))
                .toList();

        List<SwingPoint> lows = allSwingPoints.stream()
                .filter(point -> "LOW".equals(point.type()))
                .toList();

        BigDecimal latestClose = candles.get(0).getClose();

        OffsetDateTime latestCandleTime =
                candles.get(0).getCandleTime();

        String breakOfStructure =
                detectBreakOfStructure(candles, highs, lows);

        String swingStructure =
                determineSwingStructure(highs, lows);

        String direction =
                determineDirection(
                        swingStructure,
                        breakOfStructure
                );

        SwingPoint latestHigh =
                highs.isEmpty()
                        ? null
                        : highs.get(highs.size() - 1);

        SwingPoint latestLow =
                lows.isEmpty()
                        ? null
                        : lows.get(lows.size() - 1);

        int responseStartIndex = Math.max(
                0,
                allSwingPoints.size() - MAX_RESPONSE_SWING_POINTS
        );

        List<SwingPoint> responseSwingPoints =
                List.copyOf(
                        allSwingPoints.subList(
                                responseStartIndex,
                                allSwingPoints.size()
                        )
                );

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
                latestCandleTime,
                candles.size(),
                OffsetDateTime.now()
        );

        return new MarketAnalysisContext(
                trend,
                candles,
                allSwingPoints
        );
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

    /**
     * Strict OHLC validation.
     * Every price must be inside the candle's high/low range.
     */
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

    /**
     * Validates candle timestamps against the actual Forex
     * market calendar.
     *
     * Intraday candles:
     * The candle opening timestamp must be inside an open session.
     *
     * Daily candles:
     * A daily candle represents the session beginning at 17:00
     * New York time and ending at the next 17:00 boundary.
     *
     * A Sunday daily candle is valid if its session contains
     * actual open market time after the Sunday reopening.
     *
     * Uses MarketSessionService as the source of truth for:
     * - Weekends
     * - Sunday reopening
     * - Friday closing
     * - Daily market breaks
     * - Configured holidays
     */
    private boolean isValidMarketSessionCandle(
            MarketPrice candle,
            String timeframe) {

        if (candle == null || candle.getCandleTime() == null) {
            return false;
        }

        Instant candleInstant =
                candle.getCandleTime().toInstant();

        /*
         * Intraday candles must start while the market is open.
         */
        if (!"1D".equals(timeframe)) {
            return marketSessionService.isMarketOpenAt(
                    candleInstant
            );
        }

        /*
         * Daily candle session:
         * 17:00 New York time -> next day 17:00 New York time.
         *
         * Using ZonedDateTime preserves daylight-saving changes.
         */
        ZonedDateTime candleTime =
                candle.getCandleTime()
                        .atZoneSameInstant(MARKET_ZONE);

        ZonedDateTime sessionStart =
                candleTime.toLocalDate()
                        .atTime(DAILY_SESSION_START)
                        .atZone(MARKET_ZONE);

        ZonedDateTime sessionEnd =
                sessionStart.toLocalDate()
                        .plusDays(1)
                        .atTime(DAILY_SESSION_START)
                        .atZone(MARKET_ZONE);

        /*
         * A daily candle is valid if its session contains
         * at least one open market interval.
         *
         * Checking at 15-minute intervals respects the
         * Forex market's daily break and weekly closures.
         */
        ZonedDateTime checkTime =
                sessionStart.plusMinutes(15);

        while (checkTime.isBefore(sessionEnd)) {

            if (marketSessionService.isMarketOpenAt(
                    checkTime.toInstant())) {
                return true;
            }

            checkTime = checkTime.plusMinutes(15);
        }

        return false;
    }

    /**
     * Detects confirmed swing highs and lows.
     *
     * Input: newest first.
     * Output: chronological swing points.
     *
     * A swing requires two completed candles on both sides.
     */
    private List<SwingPoint> detectSwingPoints(
            List<MarketPrice> candlesNewestFirst) {

        List<SwingCandidate> candidates = new ArrayList<>();

        for (int i = candlesNewestFirst.size() - SWING_LOOKBACK - 1;
             i >= SWING_LOOKBACK;
             i--) {

            MarketPrice current = candlesNewestFirst.get(i);

            boolean isSwingHigh = true;
            boolean isSwingLow = true;

            for (int offset = 1;
                 offset <= SWING_LOOKBACK;
                 offset++) {

                MarketPrice newer =
                        candlesNewestFirst.get(i - offset);

                MarketPrice older =
                        candlesNewestFirst.get(i + offset);

                if (current.getHigh().compareTo(newer.getHigh()) <= 0
                        || current.getHigh().compareTo(older.getHigh()) <= 0) {
                    isSwingHigh = false;
                }

                if (current.getLow().compareTo(newer.getLow()) >= 0
                        || current.getLow().compareTo(older.getLow()) >= 0) {
                    isSwingLow = false;
                }
            }

            if (isSwingHigh && isSwingLow) {
                continue;
            }

            if (isSwingHigh) {
                candidates.add(
                        new SwingCandidate(
                                "HIGH",
                                current.getHigh(),
                                current.getCandleTime()
                        )
                );
            }

            if (isSwingLow) {
                candidates.add(
                        new SwingCandidate(
                                "LOW",
                                current.getLow(),
                                current.getCandleTime()
                        )
                );
            }
        }

        candidates.sort(
                Comparator.comparing(SwingCandidate::candleTime)
        );

        List<SwingCandidate> normalized =
                normalizeSwingCandidates(candidates);

        return classifySwingCandidates(normalized);
    }

    /**
     * Removes consecutive same-type swing candidates.
     * Keeps the most extreme candidate.
     */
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

    /**
     * Classifies swing points into HH, HL, LH and LL.
     */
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
                                        previousHigh.price()
                                )) {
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
                                        previousLow.price()
                                )) {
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

        if (current == null || previous == null) {
            return 0;
        }

        BigDecimal difference =
                current.subtract(previous).abs();

        BigDecimal allowedDifference =
                previous.abs()
                        .multiply(SWING_TOLERANCE_PERCENT)
                        .divide(
                                ONE_HUNDRED,
                                12,
                                RoundingMode.HALF_UP
                        );

        if (difference.compareTo(allowedDifference) <= 0) {
            return 0;
        }

        return current.compareTo(previous) > 0 ? 1 : -1;
    }

    /**
     * Determines the latest structural pattern.
     */
    private String determineSwingStructure(
            List<SwingPoint> highs,
            List<SwingPoint> lows) {

        if (highs.size() < 2 || lows.size() < 2) {
            return "INSUFFICIENT_SWINGS";
        }

        SwingPoint latestHigh =
                highs.get(highs.size() - 1);

        SwingPoint latestLow =
                lows.get(lows.size() - 1);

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

    /**
     * BOS has priority over the broader swing structure.
     * A BOS is directional evidence, not an automatic trade signal.
     */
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

    /**
     * Finds the most recent confirmed close-based BOS.
     *
     * Candle order is already normalized by analyzeContext.
     * One candle index map is built and shared across all swings.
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

    /**
     * A BOS must happen after the swing's two-candle
     * right-side confirmation period.
     *
     * Requires a close crossing the swing level.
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

        int confirmationIndex =
                swingIndex + SWING_LOOKBACK;

        if (confirmationIndex >= chronologicalCandles.size()) {
            return null;
        }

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
                    return new BosEvent("BULLISH_BOS", i);
                }

            } else {

                boolean crossedBelow =
                        previousClose.compareTo(swing.price()) >= 0
                                && currentClose.compareTo(swing.price()) < 0;

                if (crossedBelow) {
                    return new BosEvent("BEARISH_BOS", i);
                }
            }
        }

        return null;
    }

    /**
     * Determines the latest completed candle boundary.
     *
     * Existing timeframe boundary logic is preserved.
     */
    private OffsetDateTime calculateCompletedBefore(String timeframe) {

        if ("1D".equals(timeframe)) {

            ZonedDateTime nowNY =
                    OffsetDateTime.now()
                            .atZoneSameInstant(MARKET_ZONE);

            ZonedDateTime latestSessionBoundary =
                    nowNY.toLocalTime().compareTo(
                            DAILY_SESSION_START
                    ) >= 0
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
                    "Unsupported timeframe: " + timeframe
            );
        };

        Instant now = Instant.now();
        long intervalSeconds = duration.getSeconds();

        long completedBoundaryEpoch =
                Math.floorDiv(
                        now.getEpochSecond(),
                        intervalSeconds
                ) * intervalSeconds;

        long latestCompletedCandleStart =
                completedBoundaryEpoch - intervalSeconds;

        return OffsetDateTime.ofInstant(
                Instant.ofEpochSecond(latestCompletedCandleStart),
                ZoneOffset.UTC
        );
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

    public record MarketAnalysisContext(
            TrendResult trend,
            List<MarketPrice> candlesNewestFirst,
            List<SwingPoint> allSwingPoints
    ) {
        public MarketAnalysisContext {
            if (trend == null) {
                throw new IllegalArgumentException(
                        "Trend result is required."
                );
            }

            candlesNewestFirst =
                    List.copyOf(candlesNewestFirst);

            allSwingPoints =
                    List.copyOf(allSwingPoints);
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
    ) {

        public TrendResult(
                String string,
                String string2,
                String string3,
                String string4,
                String string5,
                BigDecimal bigDecimal,
                BigDecimal bigDecimal2,
                List<SwingPoint> of,
                BigDecimal bigDecimal3,
                OffsetDateTime plusMinutes,
                int size) {

            this(
                    string,
                    string2,
                    string3,
                    string4,
                    string5,
                    null,
                    null,
                    of,
                    bigDecimal3,
                    plusMinutes,
                    size,
                    OffsetDateTime.now()
            );
        }
    }
}
