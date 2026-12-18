
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class LiquidityAnalysisServiceTest {

    private LiquidityAnalysisService liquidityAnalysisService;

    @BeforeEach
    void setUp() {
        liquidityAnalysisService =
                new LiquidityAnalysisService(mock(MarketTrendService.class));
    }

    @Test
    void shouldDetectBearishSweepOfEqualHighsWithinLastThreeCandles() {

        OffsetDateTime baseTime =
                OffsetDateTime.parse("2026-12-01T00:00:00Z");

        List<MarketPrice> candles = new ArrayList<>();

        for (int i = 0; i < 25; i++) {
            OffsetDateTime time = baseTime.plusMinutes(i * 15L);

            BigDecimal high = decimal("101");
            BigDecimal close = decimal("100");

            if (i == 23) {
                high = decimal("111");
                close = decimal("109");
            }

            candles.add(createCandle(
                    time, decimal("100"), high,
                    decimal("99"), close
            ));
        }

        List<MarketTrendService.SwingPoint> swings = List.of(
                new MarketTrendService.SwingPoint(
                        "HIGH", "HH", decimal("110"),
                        baseTime.plusMinutes(5 * 15L)
                ),
                new MarketTrendService.SwingPoint(
                        "HIGH", "LH", decimal("110"),
                        baseTime.plusMinutes(10 * 15L)
                )
        );

        LiquidityAnalysisService.LiquidityResult result =
                analyze(candles, swings, baseTime);

        assertNotNull(result.latestSweep());

        assertEquals(
                LiquidityAnalysisService.SweepDirection.BEARISH,
                result.latestSweep().direction()
        );

        assertEquals(
                0,
                decimal("110").compareTo(result.latestSweep().sweptLevel())
        );

        assertEquals(
                baseTime.plusMinutes(23 * 15L),
                result.latestSweep().candleTime()
        );
    }

    @Test
    void shouldDetectBullishSweepOfEqualLowsWithinLastThreeCandles() {

        OffsetDateTime baseTime =
                OffsetDateTime.parse("2026-12-02T00:00:00Z");

        List<MarketPrice> candles = new ArrayList<>();

        for (int i = 0; i < 25; i++) {
            OffsetDateTime time = baseTime.plusMinutes(i * 15L);

            BigDecimal low = decimal("99");
            BigDecimal close = decimal("100");

            if (i == 23) {
                low = decimal("89");
                close = decimal("91");
            }

            candles.add(createCandle(
                    time, decimal("100"), decimal("101"),
                    low, close
            ));
        }

        List<MarketTrendService.SwingPoint> swings = List.of(
                new MarketTrendService.SwingPoint(
                        "LOW", "LL", decimal("90"),
                        baseTime.plusMinutes(5 * 15L)
                ),
                new MarketTrendService.SwingPoint(
                        "LOW", "HL", decimal("90"),
                        baseTime.plusMinutes(10 * 15L)
                )
        );

        LiquidityAnalysisService.LiquidityResult result =
                analyze(candles, swings, baseTime);

        assertNotNull(result.latestSweep());

        assertEquals(
                LiquidityAnalysisService.SweepDirection.BULLISH,
                result.latestSweep().direction()
        );

        assertEquals(
                0,
                decimal("90").compareTo(result.latestSweep().sweptLevel())
        );

        assertEquals(
                baseTime.plusMinutes(23 * 15L),
                result.latestSweep().candleTime()
        );
    }

    @Test
    void shouldIgnoreHistoricalSweepOutsideLastThreeCandles() {

        OffsetDateTime baseTime =
                OffsetDateTime.parse("2026-12-03T00:00:00Z");

        List<MarketPrice> candles = new ArrayList<>();

        for (int i = 0; i < 25; i++) {
            OffsetDateTime time = baseTime.plusMinutes(i * 15L);

            BigDecimal high = decimal("101");
            BigDecimal close = decimal("100");

            // This sweep is historical, not within the latest
            // three candles (22, 23, and 24).
            if (i == 20) {
                high = decimal("111");
                close = decimal("109");
            }

            candles.add(createCandle(
                    time, decimal("100"), high,
                    decimal("99"), close
            ));
        }

        List<MarketTrendService.SwingPoint> swings = List.of(
                new MarketTrendService.SwingPoint(
                        "HIGH", "HH", decimal("110"),
                        baseTime.plusMinutes(5 * 15L)
                ),
                new MarketTrendService.SwingPoint(
                        "HIGH", "LH", decimal("110"),
                        baseTime.plusMinutes(10 * 15L)
                )
        );

        LiquidityAnalysisService.LiquidityResult result =
                analyze(candles, swings, baseTime);

        assertNotNull(result.latestSweep());

        assertEquals(
                LiquidityAnalysisService.SweepDirection.NONE,
                result.latestSweep().direction()
        );

        assertEquals(
                null,
                result.latestSweep().sweptLevel()
        );

        assertEquals(
                baseTime.plusMinutes(24 * 15L),
                result.latestSweep().candleTime()
        );

        // Historical swept-level classification is preserved.
        assertEquals(1, result.reservedLevels().size());

        assertTrue(
                !result.reservedLevels().get(0).active()
        );
    }

    @Test
    void shouldDetectMostRecentSweepWhenMultipleRecentSweepsExist() {

        OffsetDateTime baseTime =
                OffsetDateTime.parse("2026-12-04T00:00:00Z");

        List<MarketPrice> candles = new ArrayList<>();

        for (int i = 0; i < 25; i++) {
            OffsetDateTime time = baseTime.plusMinutes(i * 15L);

            BigDecimal high = decimal("101");
            BigDecimal close = decimal("100");

            if (i == 22 || i == 24) {
                high = decimal("111");
                close = decimal("109");
            }

            candles.add(createCandle(
                    time, decimal("100"), high,
                    decimal("99"), close
            ));
        }

        List<MarketTrendService.SwingPoint> swings = List.of(
                new MarketTrendService.SwingPoint(
                        "HIGH", "HH", decimal("110"),
                        baseTime.plusMinutes(5 * 15L)
                ),
                new MarketTrendService.SwingPoint(
                        "HIGH", "LH", decimal("110"),
                        baseTime.plusMinutes(10 * 15L)
                )
        );

        LiquidityAnalysisService.LiquidityResult result =
                analyze(candles, swings, baseTime);

        assertEquals(
                LiquidityAnalysisService.SweepDirection.BEARISH,
                result.latestSweep().direction()
        );

        assertEquals(
                baseTime.plusMinutes(24 * 15L),
                result.latestSweep().candleTime()
        );
    }

    private LiquidityAnalysisService.LiquidityResult analyze(
            List<MarketPrice> chronologicalCandles,
            List<MarketTrendService.SwingPoint> swingPoints,
            OffsetDateTime baseTime
    ) {
        List<MarketPrice> newestFirst =
                new ArrayList<>(chronologicalCandles);

        Collections.reverse(newestFirst);

        OffsetDateTime latestTime =
                baseTime.plusMinutes(24 * 15L);

        MarketTrendService.TrendResult trend =
                new MarketTrendService.TrendResult(
                        "XAU/USD",
                        "15M",
                        "BULLISH",
                        "HIGHER_HIGH_HIGHER_LOW",
                        "NONE",
                        null,
                        null,
                        swingPoints,
                        decimal("100"),
                        latestTime,
                        25,
                        latestTime
                );

        MarketTrendService.MarketAnalysisContext context =
                new MarketTrendService.MarketAnalysisContext(
                        trend,
                        newestFirst,
                        swingPoints
                );

        return liquidityAnalysisService.analyze(context);
    }

    private MarketPrice createCandle(
            OffsetDateTime time,
            BigDecimal open,
            BigDecimal high,
            BigDecimal low,
            BigDecimal close
    ) {
        MarketPrice candle = new MarketPrice();

        candle.setTimeframe("15M");
        candle.setCandleTime(time);
        candle.setOpen(open);
        candle.setHigh(high);
        candle.setLow(low);
        candle.setClose(close);
        candle.setSourceTimestamp(time);
        candle.setRetrievedAt(time);

        return candle;
    }

    private BigDecimal decimal(String value) {
        return new BigDecimal(value);
    }
}
