
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.exception.ResourceNotFoundException;
import com.getaneh.forexpulse.marketdata.MarketSessionService;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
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

    private static final Duration FIFTEEN_MINUTE_MAX_DELAY =
            Duration.ofMinutes(5);

    private static final Duration FOUR_HOUR_MAX_DELAY =
            Duration.ofHours(1);

    private final InstrumentRepository instrumentRepository;
    private final MarketPriceRepository marketPriceRepository;
    private final MarketSessionService marketSessionService;
    private final Clock clock;

    /*
     * Spring uses this explicitly selected constructor.
     * Production time is supplied by the system UTC clock.
     */
    @Autowired
    public MarketTrendService(
            InstrumentRepository instrumentRepository,
            MarketPriceRepository marketPriceRepository,
            MarketSessionService marketSessionService) {

        this(
                instrumentRepository,
                marketPriceRepository,
                marketSessionService,
                Clock.systemUTC()
        );
    }

    /*
     * Package-private constructor for deterministic tests.
     */
    MarketTrendService(
            InstrumentRepository instrumentRepository,
            MarketPriceRepository marketPriceRepository,
            MarketSessionService marketSessionService,
            Clock clock) {

        this.instrumentRepository = instrumentRepository;
        this.marketPriceRepository = marketPriceRepository;
        this.marketSessionService = marketSessionService;
        this.clock = clock;
    }

    public TrendResult analyze(String symbol, String timeframe) {
        return analyzeContext(symbol, timeframe).trend();
    }

    public OffsetDateTime getLatestValidCompletedCandleTime(
            String symbol,
            String timeframe) {

        String normalizedSymbol = normalizeSymbol(symbol);
        String normalizedTimeframe = normalizeTimeframe(timeframe);

        Instant now = clock.instant();

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Instrument not found: " + normalizedSymbol
                ));

        OffsetDateTime completedBefore =
                calculateCompletedBefore(normalizedTimeframe, now);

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

        List<MarketPrice> validCandles =
                new ArrayList<>(retrievedCandles);

        validCandles.removeIf(candle ->
                !hasValidOhlc(candle)
                        || !isValidMarketSessionCandle(
                                candle,
                                normalizedTimeframe
                        )
        );

        validCandles.sort(
                Comparator.comparing(MarketPrice::getCandleTime)
                        .reversed()
        );

        if (validCandles.size() < (SWING_LOOKBACK * 2) + 1) {
            throw new IllegalArgumentException(
                    "At least 5 valid completed market-session candles "
                            + "are required. Available: "
                            + validCandles.size()
            );
        }

        validateLatestCandleFreshness(
                validCandles.get(0),
                normalizedTimeframe,
                now
        );

        return validCandles.get(0).getCandleTime();
    }

    public MarketAnalysisContext analyzeContext(
            String symbol,
            String timeframe) {

        String normalizedSymbol = normalizeSymbol(symbol);
        String normalizedTimeframe = normalizeTimeframe(timeframe);

        Instant now = clock.instant();

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Instrument not found: " + normalizedSymbol
                ));

        OffsetDateTime completedBefore =
                calculateCompletedBefore(normalizedTimeframe, now);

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

        List<MarketPrice> candles =
                new ArrayList<>(retrievedCandles);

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

        validateLatestCandleFreshness(
                candles.get(0),
                normalizedTimeframe,
                now
        );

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
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC)
        );

        return new MarketAnalysisContext(
                trend,
                candles,
                allSwingPoints
        );
    }

    /*
     * Package-private so the test class can verify the exact
     * freshness boundaries without needing database setup.
     */
    void validateLatestCandleFreshness(
            MarketPrice candle,
            String timeframe,
            Instant now) {

        Duration candleDuration;
        Duration maximumDelay;

        switch (timeframe) {

            case "15M" -> {
                candleDuration = Duration.ofMinutes(15);
                maximumDelay = FIFTEEN_MINUTE_MAX_DELAY;
            }

            case "4H" -> {
                candleDuration = Duration.ofHours(4);
                maximumDelay = FOUR_HOUR_MAX_DELAY;
            }

            default -> {
                return;
            }
        }

        if (candle == null || candle.getCandleTime() == null) {
            throw new IllegalStateException(
                    "Cannot validate candle freshness: "
                            + "candle timestamp is missing."
            );
        }

        Instant completionTime =
                candle.getCandleTime()
                        .toInstant()
                        .plus(candleDuration);

        Duration delay =
                Duration.between(completionTime, now);

        if (delay.isNegative()) {
            throw new IllegalStateException(
                    "Incomplete candle rejected. "
                            + "Timeframe=" + timeframe
                            + ", candleTime=" + candle.getCandleTime()
                            + ", completionTime=" + completionTime
            );
        }

        if (delay.compareTo(maximumDelay) > 0) {
            throw new IllegalStateException(
                    "Stale candle rejected. "
                            + "Timeframe=" + timeframe
                            + ", candleTime=" + candle.getCandleTime()
                            + ", completionTime=" + completionTime
                            + ", delay=" + delay
                            + ", maximumAllowedDelay=" + maximumDelay
            );
        }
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

    private boolean isValidMarketSessionCandle(
            MarketPrice candle,
            String timeframe) {

        if (candle == null || candle.getCandleTime() == null) {
            return false;
        }

        Instant candleInstant =
                candle.getCandleTime().toInstant();

        if (!"1D".equals(timeframe)) {
            return marketSessionService.isMarketOpenAt(
                    candleInstant
            );
        }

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

    private OffsetDateTime calculateCompletedBefore(
            String timeframe,
            Instant now) {

        if ("1D".equals(timeframe)) {

            ZonedDateTime nowNY =
                    OffsetDateTime.ofInstant(now, ZoneOffset.UTC)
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
