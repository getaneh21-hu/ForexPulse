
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
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class PullbackAnalysisService {

    private static final ZoneId MARKET_ZONE =
            ZoneId.of("America/New_York");

    private static final int CANDLE_LIMIT = 40;
    private static final int MINIMUM_CANDLES = 12;
    private static final int RANGE_LOOKBACK = 10;

    private static final BigDecimal LARGE_CANDLE_MULTIPLIER =
            new BigDecimal("2.0");

    private final MarketTrendService marketTrendService;
    private final SupportResistanceService supportResistanceService;
    private final InstrumentRepository instrumentRepository;
    private final MarketPriceRepository marketPriceRepository;

    public PullbackAnalysisService(
            MarketTrendService marketTrendService,
            SupportResistanceService supportResistanceService,
            InstrumentRepository instrumentRepository,
            MarketPriceRepository marketPriceRepository) {

        this.marketTrendService = marketTrendService;
        this.supportResistanceService = supportResistanceService;
        this.instrumentRepository = instrumentRepository;
        this.marketPriceRepository = marketPriceRepository;
    }

    public PullbackResult analyze(String symbol, String timeframe) {

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        MarketTrendService.TrendResult trend =
                marketTrendService.analyze(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        SupportResistanceService.SupportResistanceResult levels =
                supportResistanceService.analyze(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        BigDecimal latestClose = trend.latestClose();

        if (latestClose == null || trend.latestCandleTime() == null) {
            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    false,
                    "NEUTRAL",
                    "INSUFFICIENT_DATA",
                    null,
                    latestClose
            );
        }

        String direction = trend.direction();

        if (!"BULLISH".equals(direction)
                && !"BEARISH".equals(direction)) {
            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    false,
                    "NEUTRAL",
                    "NO_CLEAR_MARKET_TREND",
                    null,
                    latestClose
            );
        }

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Instrument not found: " + normalizedSymbol
                        )
                );

        List<MarketPrice> candles =
                marketPriceRepository.findCompletedCandles(
                        instrument,
                        normalizedTimeframe,
                        trend.latestCandleTime(),
                        PageRequest.of(0, CANDLE_LIMIT)
                );

        if (candles == null || candles.size() < MINIMUM_CANDLES) {
            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    false,
                    direction,
                    "INSUFFICIENT_CANDLE_HISTORY",
                    null,
                    latestClose
            );
        }

        List<MarketPrice> chronologicalCandles =
                new ArrayList<>(candles);

        chronologicalCandles.removeIf(this::isWeekend);
        Collections.reverse(chronologicalCandles);

        if (chronologicalCandles.size() < MINIMUM_CANDLES) {
            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    false,
                    direction,
                    "INSUFFICIENT_WEEKDAY_CANDLES",
                    null,
                    latestClose
            );
        }

        int lastIndex = chronologicalCandles.size() - 1;

        MarketPrice latest = chronologicalCandles.get(lastIndex);

        boolean bullish = "BULLISH".equals(direction);

        /*
         * A continuation candle moves in the original trend direction.
         * Otherwise, the latest candle may still belong to the retracement.
         */
        boolean latestIsContinuation =
                bullish
                        ? isBullishCandle(latest)
                        : isBearishCandle(latest);

        int pullbackEndIndex =
                latestIsContinuation ? lastIndex - 1 : lastIndex;

        if (pullbackEndIndex < 1) {
            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    false,
                    direction,
                    "NO_RETRACEMENT_CANDLES",
                    null,
                    latestClose
            );
        }

        /*
         * Find consecutive candles moving against the trend.
         */
        int pullbackStartIndex = pullbackEndIndex;

        while (pullbackStartIndex >= 0) {

            MarketPrice candle =
                    chronologicalCandles.get(pullbackStartIndex);

            boolean opposing =
                    bullish
                            ? isBearishCandle(candle)
                            : isBullishCandle(candle);

            if (!opposing) {
                break;
            }

            pullbackStartIndex--;
        }

        pullbackStartIndex++;

        int pullbackCandleCount =
                pullbackEndIndex - pullbackStartIndex + 1;

        if (pullbackCandleCount < 1 || pullbackStartIndex < 1) {
            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    false,
                    direction,
                    "NO_CLEAR_OPPOSING_RETRACEMENT",
                    null,
                    latestClose
            );
        }

        /*
         * Confirm that a trend-direction impulse preceded the pullback.
         */
        boolean impulseFound = false;

        int impulseStart =
                Math.max(0, pullbackStartIndex - 3);

        for (int i = pullbackStartIndex - 1;
             i >= impulseStart;
             i--) {

            MarketPrice candle = chronologicalCandles.get(i);

            if (bullish && isBullishCandle(candle)) {
                impulseFound = true;
                break;
            }

            if (!bullish && isBearishCandle(candle)) {
                impulseFound = true;
                break;
            }
        }

        if (!impulseFound) {
            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    false,
                    direction,
                    "NO_PRECEDING_TREND_IMPULSE",
                    null,
                    latestClose
            );
        }

        /*
         * Bullish: retracement wick must break the previous candle's low.
         * Bearish: retracement wick must break the previous candle's high.
         */
        boolean wickBreakFound = false;

        for (int i = pullbackStartIndex;
             i <= pullbackEndIndex;
             i++) {

            MarketPrice current = chronologicalCandles.get(i);
            MarketPrice previous = chronologicalCandles.get(i - 1);

            if (bullish
                    && current.getLow().compareTo(
                            previous.getLow()) < 0) {
                wickBreakFound = true;
            }

            if (!bullish
                    && current.getHigh().compareTo(
                            previous.getHigh()) > 0) {
                wickBreakFound = true;
            }
        }

        if (!wickBreakFound) {
            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    false,
                    direction,
                    "NO_PREVIOUS_CANDLE_WICK_BREAK",
                    null,
                    latestClose
            );
        }

        /*
         * Reject unusually large candles moving against the trend.
         */
        for (int i = pullbackStartIndex;
             i <= pullbackEndIndex;
             i++) {

            BigDecimal averageRange =
                    calculateAverageRange(
                            chronologicalCandles,
                            i,
                            RANGE_LOOKBACK
                    );

            if (averageRange == null
                    || averageRange.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            MarketPrice candle = chronologicalCandles.get(i);

            BigDecimal candleRange =
                    candle.getHigh().subtract(candle.getLow());

            BigDecimal maximumRange =
                    averageRange.multiply(LARGE_CANDLE_MULTIPLIER);

            if (candleRange.compareTo(maximumRange) > 0) {
                return result(
                        normalizedSymbol,
                        normalizedTimeframe,
                        false,
                        direction,
                        "INVALIDATED_BY_UNUSUALLY_LARGE_OPPOSING_CANDLE",
                        null,
                        latestClose
                );
            }
        }

        /*
         * Reject a retracement that closes beyond the latest
         * confirmed swing against the prevailing trend.
         */
        if (bullish
                && trend.latestSwingLow() != null
                && latestClose.compareTo(
                        trend.latestSwingLow().price()) < 0) {

            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    false,
                    direction,
                    "INVALIDATED_BY_BEARISH_STRUCTURE_BREAK",
                    null,
                    latestClose
            );
        }

        if (!bullish
                && trend.latestSwingHigh() != null
                && latestClose.compareTo(
                        trend.latestSwingHigh().price()) > 0) {

            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    false,
                    direction,
                    "INVALIDATED_BY_BULLISH_STRUCTURE_BREAK",
                    null,
                    latestClose
            );
        }

        /*
         * The retracement must interact with a relevant
         * support or resistance zone.
         */
        List<SupportResistanceService.PriceLevel> relevantLevels =
                bullish
                        ? levels.supportLevels()
                        : levels.resistanceLevels();

        SupportResistanceService.PriceLevel selectedLevel =
                findIntersectingLevel(
                        relevantLevels,
                        chronologicalCandles,
                        pullbackStartIndex,
                        pullbackEndIndex
                );

        if (selectedLevel == null) {
            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    false,
                    direction,
                    "RETRACEMENT_WITHOUT_RELEVANT_SUPPORT_RESISTANCE",
                    null,
                    latestClose
            );
        }

        /*
         * A retracement is not confirmed until a candle
         * resumes the original direction and closes beyond
         * the previous candle's opposite extreme.
         */
        if (!latestIsContinuation) {
            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    true,
                    direction,
                    "POTENTIAL_PULLBACK_RETRACEMENT_IN_PROGRESS",
                    selectedLevel,
                    latestClose
            );
        }

        MarketPrice previous =
                chronologicalCandles.get(lastIndex - 1);

        boolean continuationConfirmed =
                bullish
                        ? latestClose.compareTo(
                                previous.getHigh()) > 0
                        : latestClose.compareTo(
                                previous.getLow()) < 0;

        if (!continuationConfirmed) {
            return result(
                    normalizedSymbol,
                    normalizedTimeframe,
                    true,
                    direction,
                    "PULLBACK_VALIDATING_CONTINUATION_NOT_CONFIRMED",
                    selectedLevel,
                    latestClose
            );
        }

        return result(
                normalizedSymbol,
                normalizedTimeframe,
                true,
                direction,
                bullish
                        ? "CONFIRMED_BULLISH_PULLBACK"
                        : "CONFIRMED_BEARISH_PULLBACK",
                selectedLevel,
                latestClose
        );
    }

    private SupportResistanceService.PriceLevel findIntersectingLevel(
            List<SupportResistanceService.PriceLevel> levels,
            List<MarketPrice> candles,
            int startIndex,
            int endIndex) {

        if (levels == null || levels.isEmpty()) {
            return null;
        }

        for (SupportResistanceService.PriceLevel level : levels) {

            for (int i = startIndex; i <= endIndex; i++) {

                MarketPrice candle = candles.get(i);

                boolean intersects =
                        candle.getLow().compareTo(
                                level.upperPrice()) <= 0
                                && candle.getHigh().compareTo(
                                        level.lowerPrice()) >= 0;

                if (intersects) {
                    return level;
                }
            }
        }

        return null;
    }

    private BigDecimal calculateAverageRange(
            List<MarketPrice> candles,
            int beforeIndex,
            int lookback) {

        BigDecimal total = BigDecimal.ZERO;
        int count = 0;

        int start = Math.max(0, beforeIndex - lookback);

        for (int i = start; i < beforeIndex; i++) {

            MarketPrice candle = candles.get(i);

            total = total.add(
                    candle.getHigh().subtract(candle.getLow())
            );

            count++;
        }

        if (count == 0) {
            return null;
        }

        return total.divide(
                BigDecimal.valueOf(count),
                8,
                RoundingMode.HALF_UP
        );
    }

    private boolean isBullishCandle(MarketPrice candle) {
        return candle.getClose().compareTo(
                candle.getOpen()) > 0;
    }

    private boolean isBearishCandle(MarketPrice candle) {
        return candle.getClose().compareTo(
                candle.getOpen()) < 0;
    }

    private boolean isWeekend(MarketPrice candle) {

        DayOfWeek day = candle.getCandleTime()
                .atZoneSameInstant(MARKET_ZONE)
                .getDayOfWeek();

        return day == DayOfWeek.SATURDAY
                || day == DayOfWeek.SUNDAY;
    }

    private PullbackResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            SupportResistanceService.PriceLevel level,
            BigDecimal latestClose) {

        return new PullbackResult(
                symbol,
                timeframe,
                detected,
                direction,
                reason,
                level,
                latestClose,
                OffsetDateTime.now()
        );
    }

    public record PullbackResult(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            SupportResistanceService.PriceLevel level,
            BigDecimal latestClose,
            OffsetDateTime analyzedAt
    ) {}
}
