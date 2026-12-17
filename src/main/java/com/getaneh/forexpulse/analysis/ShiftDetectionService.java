
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class ShiftDetectionService {

    private final MarketTrendService marketTrendService;
    private final LiquidityAnalysisService liquidityAnalysisService;

    public ShiftDetectionService(
            MarketTrendService marketTrendService,
            LiquidityAnalysisService liquidityAnalysisService) {

        this.marketTrendService = marketTrendService;
        this.liquidityAnalysisService = liquidityAnalysisService;
    }

    /**
     * Compatibility entry point.
     * Creates one shared market analysis context.
     */
    public ShiftResult analyze(String symbol, String timeframe) {

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);

        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        MarketTrendService.MarketAnalysisContext context =
                marketTrendService.analyzeContext(
                        normalizedSymbol,
                        normalizedTimeframe
                );

        return analyze(context);
    }

    /**
     * A market shift requires:
     * 1. An opposite liquidity sweep.
     * 2. A candle-body close beyond the confirmed swing
     *    level in the proposed reversal direction.
     */
    public ShiftResult analyze(
            MarketTrendService.MarketAnalysisContext context) {

        if (context == null || context.trend() == null) {
            throw new IllegalArgumentException(
                    "Market analysis context and trend are required."
            );
        }

        MarketTrendService.TrendResult trend = context.trend();

        String symbol = trend.symbol();
        String timeframe = trend.timeframe();

        LiquidityAnalysisService.LiquidityResult liquidity =
                liquidityAnalysisService.analyze(context);

        LiquidityAnalysisService.SweepResult sweep =
                liquidity.latestSweep();

        if (sweep == null
                || sweep.direction()
                == LiquidityAnalysisService.SweepDirection.NONE) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "NO_LIQUIDITY_SWEEP",
                    null
            );
        }

        if (sweep.sweptLevel() == null) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "LIQUIDITY_SWEEP_WITHOUT_REFERENCE_LEVEL",
                    null
            );
        }

        String previousTrend = trend.direction();

        if (!"BULLISH".equals(previousTrend)
                && !"BEARISH".equals(previousTrend)) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "NO_CLEAR_PREVIOUS_TREND",
                    sweep.sweptLevel()
            );
        }

        String sweepDirection = sweep.direction().name();

        boolean oppositeSweep =
                ("BULLISH".equals(previousTrend)
                        && "BEARISH".equals(sweepDirection))
                || ("BEARISH".equals(previousTrend)
                        && "BULLISH".equals(sweepDirection));

        if (!oppositeSweep) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "SWEEP_NOT_AGAINST_PREVIOUS_TREND",
                    sweep.sweptLevel()
            );
        }

        List<MarketPrice> candles =
                context.candlesNewestFirst();

        if (candles == null || candles.size() < 3) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "INSUFFICIENT_CANDLES_FOR_SHIFT_CONFIRMATION",
                    sweep.sweptLevel()
            );
        }

        MarketTrendService.SwingPoint referenceSwing =
                "BULLISH".equals(previousTrend)
                        ? trend.latestSwingLow()
                        : trend.latestSwingHigh();

        if (referenceSwing == null
                || referenceSwing.price() == null
                || referenceSwing.candleTime() == null) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "NO_CONFIRMED_OPPOSITE_SWING_FOR_SHIFT",
                    sweep.sweptLevel()
            );
        }

        MarketPrice latestCandle = candles.stream()
                .max(Comparator.comparing(MarketPrice::getCandleTime))
                .orElse(null);

        if (latestCandle == null
                || latestCandle.getClose() == null) {

            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "LATEST_CANDLE_UNAVAILABLE",
                    sweep.sweptLevel()
            );
        }

        boolean bearishBreak =
                "BULLISH".equals(previousTrend)
                        && latestCandle.getClose()
                                .compareTo(referenceSwing.price()) < 0;

        boolean bullishBreak =
                "BEARISH".equals(previousTrend)
                        && latestCandle.getClose()
                                .compareTo(referenceSwing.price()) > 0;

        if (!bearishBreak && !bullishBreak) {
            return result(
                    symbol,
                    timeframe,
                    false,
                    "NEUTRAL",
                    "OPPOSITE_LIQUIDITY_SWEEP_WITHOUT_STRUCTURAL_CONFIRMATION",
                    referenceSwing.price()
            );
        }

        String shiftDirection =
                bearishBreak ? "BEARISH" : "BULLISH";

        return result(
                symbol,
                timeframe,
                true,
                shiftDirection,
                "CONFIRMED_MARKET_SHIFT_AFTER_OPPOSITE_LIQUIDITY_SWEEP_AND_BODY_CLOSE",
                referenceSwing.price()
        );
    }

    private ShiftResult result(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            BigDecimal referenceLevel) {

        return new ShiftResult(
                symbol,
                timeframe,
                detected,
                direction,
                reason,
                referenceLevel,
                OffsetDateTime.now()
        );
    }

    public record ShiftResult(
            String symbol,
            String timeframe,
            boolean detected,
            String direction,
            String reason,
            BigDecimal referenceLevel,
            OffsetDateTime analyzedAt
    ) {}
}
