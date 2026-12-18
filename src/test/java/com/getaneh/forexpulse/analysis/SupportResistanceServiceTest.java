
package com.getaneh.forexpulse.analysis;

import com.getaneh.forexpulse.entity.MarketPrice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class SupportResistanceServiceTest {

    private SupportResistanceService service;

    @BeforeEach
    void setUp() {
        service = new SupportResistanceService(
                mock(MarketTrendService.class)
        );
    }

    @Test
    void shouldBuildSupportAndResistanceLevels() {

        OffsetDateTime time = time("2026-12-01T00:00:00Z");

        List<MarketTrendService.SwingPoint> swings = List.of(
                swing("LOW", "LL", "3690.00", time),
                swing("LOW", "HL", "3690.20", time.plusHours(1)),
                swing("LOW", "LL", "3680.00", time.plusHours(2)),
                swing("HIGH", "HH", "3710.00", time.plusHours(3)),
                swing("HIGH", "LH", "3710.20", time.plusHours(4)),
                swing("HIGH", "HH", "3720.00", time.plusHours(5))
        );

        MarketTrendService.MarketAnalysisContext context =
                createContext("3700.00", time, swings, List.of());

        SupportResistanceService.SupportResistanceResult result =
                service.analyze(context);

        assertNotNull(result);
        assertEquals("XAU/USD", result.symbol());
        assertEquals("15M", result.timeframe());

        assertEquals(2, result.supportLevels().size());
        assertEquals(2, result.resistanceLevels().size());

        assertEquals(2, result.supportLevels().get(0).touches());
        assertEquals(2, result.resistanceLevels().get(0).touches());

        assertEquals(
                0,
                decimal("3690.00").compareTo(
                        result.nearestSupport().lowerPrice()
                )
        );

        assertEquals(
                0,
                decimal("3710.00").compareTo(
                        result.nearestResistance().lowerPrice()
                )
        );
    }

    @Test
    void shouldDetectBullishResistanceToSupportReversal() {

        OffsetDateTime base = time("2026-12-02T00:00:00Z");

        List<MarketPrice> candles = List.of(
                candle(base, "99", "100", "98", "99"),
                candle(base.plusMinutes(15), "99", "103", "99", "102"),
                candle(base.plusMinutes(30), "102", "103", "99", "101")
        );

        SupportResistanceService.PriceLevel resistance =
                new SupportResistanceService.PriceLevel(
                        SupportResistanceService.LevelType.RESISTANCE,
                        decimal("99.50"),
                        decimal("100.00"),
                        decimal("99.75"),
                        2
                );

        SupportResistanceService.SupportResistanceResult sr =
                createSupportResistanceResult(
                        List.of(),
                        List.of(resistance),
                        decimal("101"),
                        base.plusMinutes(30)
                );

        MarketTrendService.MarketAnalysisContext context =
                createContext("101", base, List.of(), candles);

        SupportResistanceService.RoleReversalResult result =
                service.analyzeRoleReversals(context, sr);

        assertEquals(1, result.reversals().size());

        SupportResistanceService.RoleReversal reversal =
                result.reversals().get(0);

        assertEquals(
                SupportResistanceService.RoleReversalDirection.RESISTANCE_TO_SUPPORT,
                reversal.direction()
        );

        assertEquals(base.plusMinutes(15), reversal.breakoutTime());
        assertEquals(base.plusMinutes(30), reversal.retestTime());
    }

    @Test
    void shouldDetectBearishSupportToResistanceReversal() {

        OffsetDateTime base = time("2026-12-03T00:00:00Z");

        List<MarketPrice> candles = List.of(
                candle(base, "101", "102", "100", "101"),
                candle(base.plusMinutes(15), "101", "101", "97", "98"),
                candle(base.plusMinutes(30), "98", "101", "97", "99")
        );

        SupportResistanceService.PriceLevel support =
                new SupportResistanceService.PriceLevel(
                        SupportResistanceService.LevelType.SUPPORT,
                        decimal("100.00"),
                        decimal("100.50"),
                        decimal("100.25"),
                        2
                );

        SupportResistanceService.SupportResistanceResult sr =
                createSupportResistanceResult(
                        List.of(support),
                        List.of(),
                        decimal("99"),
                        base.plusMinutes(30)
                );

        MarketTrendService.MarketAnalysisContext context =
                createContext("99", base, List.of(), candles);

        SupportResistanceService.RoleReversalResult result =
                service.analyzeRoleReversals(context, sr);

        assertEquals(1, result.reversals().size());

        SupportResistanceService.RoleReversal reversal =
                result.reversals().get(0);

        assertEquals(
                SupportResistanceService.RoleReversalDirection.SUPPORT_TO_RESISTANCE,
                reversal.direction()
        );

        assertEquals(base.plusMinutes(15), reversal.breakoutTime());
        assertEquals(base.plusMinutes(30), reversal.retestTime());
    }

    @Test
    void shouldNotDetectReversalWithoutConfirmedRetest() {

        OffsetDateTime base = time("2026-12-04T00:00:00Z");

        List<MarketPrice> candles = List.of(
                candle(base, "99", "100", "98", "99"),
                candle(base.plusMinutes(15), "99", "103", "99", "102"),
                candle(base.plusMinutes(30), "102", "104", "101", "103"),
                candle(base.plusMinutes(45), "103", "105", "102", "104")
        );

        SupportResistanceService.PriceLevel resistance =
                new SupportResistanceService.PriceLevel(
                        SupportResistanceService.LevelType.RESISTANCE,
                        decimal("99.50"),
                        decimal("100.00"),
                        decimal("99.75"),
                        2
                );

        SupportResistanceService.SupportResistanceResult sr =
                createSupportResistanceResult(
                        List.of(),
                        List.of(resistance),
                        decimal("104"),
                        base.plusMinutes(45)
                );

        MarketTrendService.MarketAnalysisContext context =
                createContext("104", base, List.of(), candles);

        SupportResistanceService.RoleReversalResult result =
                service.analyzeRoleReversals(context, sr);

        assertTrue(result.reversals().isEmpty());
    }

    @Test
    void shouldDetectBullishReversalThroughNormalAnalysisPipeline() {

        OffsetDateTime base = time("2026-12-05T00:00:00Z");

        List<MarketPrice> candles = List.of(
                candle(base, "99", "100", "98", "99"),
                candle(base.plusMinutes(15), "99", "103", "99", "102"),
                candle(base.plusMinutes(30), "102", "103", "99", "101")
        );

        List<MarketTrendService.SwingPoint> swings = List.of(
                swing("HIGH", "HH", "100", base)
        );

        MarketTrendService.MarketAnalysisContext context =
                createContext("101", base, swings, candles);

        SupportResistanceService.SupportResistanceResult sr =
                service.analyze(context);

        SupportResistanceService.RoleReversalResult result =
                service.analyzeRoleReversals(context, sr);

        assertEquals(
                1,
                result.reversals().size(),
                "Expected bullish reversal from the normal analysis pipeline."
        );

        assertEquals(
                SupportResistanceService.RoleReversalDirection.RESISTANCE_TO_SUPPORT,
                result.reversals().get(0).direction()
        );
    }

    @Test
    void shouldDetectBearishReversalThroughNormalAnalysisPipeline() {

        OffsetDateTime base = time("2026-12-06T00:00:00Z");

        List<MarketPrice> candles = List.of(
                candle(base, "101", "102", "100", "101"),
                candle(base.plusMinutes(15), "101", "101", "97", "98"),
                candle(base.plusMinutes(30), "98", "101", "97", "99")
        );

        List<MarketTrendService.SwingPoint> swings = List.of(
                swing("LOW", "LL", "100", base)
        );

        MarketTrendService.MarketAnalysisContext context =
                createContext("99", base, swings, candles);

        SupportResistanceService.SupportResistanceResult sr =
                service.analyze(context);

        SupportResistanceService.RoleReversalResult result =
                service.analyzeRoleReversals(context, sr);

        assertEquals(
                1,
                result.reversals().size(),
                "Expected bearish reversal from the normal analysis pipeline."
        );

        assertEquals(
                SupportResistanceService.RoleReversalDirection.SUPPORT_TO_RESISTANCE,
                result.reversals().get(0).direction()
        );
    }

    private MarketTrendService.MarketAnalysisContext createContext(
            String latestClose,
            OffsetDateTime base,
            List<MarketTrendService.SwingPoint> swings,
            List<MarketPrice> candles) {

        OffsetDateTime latestTime = candles.isEmpty()
                ? base
                : candles.stream()
                        .map(MarketPrice::getCandleTime)
                        .max(OffsetDateTime::compareTo)
                        .orElse(base);

        MarketTrendService.TrendResult trend =
                new MarketTrendService.TrendResult(
                        "XAU/USD",
                        "15M",
                        "BULLISH",
                        "HIGHER_HIGH_HIGHER_LOW",
                        "NONE",
                        null,
                        null,
                        swings,
                        decimal(latestClose),
                        latestTime,
                        candles.size(),
                        latestTime
                );

        List<MarketPrice> newestFirst = new ArrayList<>(candles);
        Collections.reverse(newestFirst);

        return new MarketTrendService.MarketAnalysisContext(
                trend,
                newestFirst,
                swings
        );
    }

    private SupportResistanceService.SupportResistanceResult
    createSupportResistanceResult(
            List<SupportResistanceService.PriceLevel> supports,
            List<SupportResistanceService.PriceLevel> resistances,
            BigDecimal latestClose,
            OffsetDateTime latestTime) {

        return new SupportResistanceService.SupportResistanceResult(
                "XAU/USD",
                "15M",
                supports,
                resistances,
                null,
                null,
                null,
                null,
                4,
                latestClose,
                latestTime,
                latestTime
        );
    }

    private MarketTrendService.SwingPoint swing(
            String type,
            String classification,
            String price,
            OffsetDateTime time) {

        return new MarketTrendService.SwingPoint(
                type,
                classification,
                decimal(price),
                time
        );
    }

    private MarketPrice candle(
            OffsetDateTime time,
            String open,
            String high,
            String low,
            String close) {

        MarketPrice candle = new MarketPrice();

        candle.setTimeframe("15M");
        candle.setCandleTime(time);
        candle.setOpen(decimal(open));
        candle.setHigh(decimal(high));
        candle.setLow(decimal(low));
        candle.setClose(decimal(close));
        candle.setSourceTimestamp(time);
        candle.setRetrievedAt(time);

        return candle;
    }

    private BigDecimal decimal(String value) {
        return new BigDecimal(value);
    }

    private OffsetDateTime time(String value) {
        return OffsetDateTime.parse(value);
    }
}
