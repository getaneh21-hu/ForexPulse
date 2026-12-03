
package com.getaneh.forexpulse.forecasting;

import com.getaneh.forexpulse.analysis.TechnicalAnalysisService;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.SentimentData;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.SentimentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Service
@Transactional(readOnly = true)
public class MultiTimeframeForecastingService {

    private static final BigDecimal REQUIRED_SENTIMENT =
            new BigDecimal("75.00");

    private static final int DEFAULT_STALE_SECONDS = 1800;

    private final TechnicalAnalysisService analysisService;
    private final InstrumentRepository instrumentRepository;
    private final SentimentRepository sentimentRepository;

    public MultiTimeframeForecastingService(
            TechnicalAnalysisService analysisService,
            InstrumentRepository instrumentRepository,
            SentimentRepository sentimentRepository) {

        this.analysisService = analysisService;
        this.instrumentRepository = instrumentRepository;
        this.sentimentRepository = sentimentRepository;
    }

    public MultiTimeframeResult analyze(String symbol) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        String normalizedSymbol = symbol.trim().toUpperCase();

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Instrument not found: " + normalizedSymbol));

        SentimentData sentiment = sentimentRepository
                .findFirstByInstrumentOrderBySourceTimestampDesc(instrument)
                .orElse(null);

        boolean sentimentUsable = isSentimentUsable(sentiment);

        BigDecimal longPercentage = sentimentUsable
                ? sentiment.getLongPercentage() : null;

        BigDecimal shortPercentage = sentimentUsable
                ? sentiment.getShortPercentage() : null;

        String provider = sentimentUsable
                ? sentiment.getDataSource().getDisplayName() : null;

        OffsetDateTime sentimentTimestamp = sentimentUsable
                ? sentiment.getSourceTimestamp() : null;

        // Short-term strategy: 15M + 4H
        var analysis15M =
                analysisService.analyze(normalizedSymbol, "15M");

        var analysis4H =
                analysisService.analyze(normalizedSymbol, "4H");

        StrategyResult shortTerm = evaluatePair(
                "SHORT_TERM",
                "15M",
                analysis15M.trend(),
                "4H",
                analysis4H.trend(),
                longPercentage,
                shortPercentage
        );

        // Longer-term strategy: 1H + 1D
        var analysis1H =
                analysisService.analyze(normalizedSymbol, "1H");

        var analysis1D =
                analysisService.analyze(normalizedSymbol, "1D");

        StrategyResult longTerm = evaluatePair(
                "LONG_TERM",
                "1H",
                analysis1H.trend(),
                "1D",
                analysis1D.trend(),
                longPercentage,
                shortPercentage
        );

        String reason;

        if (!sentimentUsable) {
            reason = "WAIT: Sentiment is missing, disabled, or stale.";
        } else if ("WAIT".equals(shortTerm.signal())
                && "WAIT".equals(longTerm.signal())) {
            reason = "WAIT: No strategy has both timeframe agreement "
                    + "and at least 75% directional sentiment.";
        } else {
            reason = "Directional sentiment threshold and timeframe "
                    + "agreement satisfied.";
        }

        return new MultiTimeframeResult(
                normalizedSymbol,
                shortTerm,
                longTerm,
                longPercentage,
                shortPercentage,
                provider,
                sentimentTimestamp,
                sentimentUsable,
                reason
        );
    }

    private boolean isSentimentUsable(SentimentData sentiment) {

        if (sentiment == null
                || sentiment.getDataSource() == null
                || !Boolean.TRUE.equals(
                        sentiment.getDataSource().getEnabled())
                || sentiment.getLongPercentage() == null
                || sentiment.getShortPercentage() == null
                || sentiment.getSourceTimestamp() == null
                || sentiment.getRetrievedAt() == null) {
            return false;
        }

        int staleSeconds = sentiment.getDataSource()
                .getStaleAfterSeconds() == null
                ? DEFAULT_STALE_SECONDS
                : sentiment.getDataSource().getStaleAfterSeconds();

        if (staleSeconds <= 0) {
            return false;
        }

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        long sourceAge = Duration.between(
                sentiment.getSourceTimestamp(), now).getSeconds();

        long retrievalAge = Duration.between(
                sentiment.getRetrievedAt(), now).getSeconds();

        return sourceAge <= staleSeconds
                && retrievalAge <= staleSeconds
                && sourceAge >= 0
                && retrievalAge >= 0;
    }

    private StrategyResult evaluatePair(
            String strategy,
            String firstTimeframe,
            String firstTrend,
            String secondTimeframe,
            String secondTrend,
            BigDecimal longPercentage,
            BigDecimal shortPercentage) {

        String firstDirection = normalizeDirection(firstTrend);
        String secondDirection = normalizeDirection(secondTrend);

        boolean agreement =
                firstDirection.equals(secondDirection)
                        && !firstDirection.equals("NEUTRAL");

        String direction = agreement
                ? firstDirection
                : "NEUTRAL";

        String signal = determineSignal(
                direction,
                longPercentage,
                shortPercentage
        );

        return new StrategyResult(
                strategy,
                firstTimeframe,
                firstDirection,
                secondTimeframe,
                secondDirection,
                agreement,
                direction,
                null,
                signal
        );
    }

    private String normalizeDirection(String trend) {

        if ("BULLISH".equalsIgnoreCase(trend)) {
            return "UP";
        }

        if ("BEARISH".equalsIgnoreCase(trend)) {
            return "DOWN";
        }

        return "NEUTRAL";
    }

    private String determineSignal(
            String direction,
            BigDecimal longPercentage,
            BigDecimal shortPercentage) {

        if (longPercentage == null || shortPercentage == null) {
            return "WAIT";
        }

        if ("UP".equals(direction)
                && longPercentage.compareTo(REQUIRED_SENTIMENT) >= 0) {
            return "BUY";
        }

        if ("DOWN".equals(direction)
                && shortPercentage.compareTo(REQUIRED_SENTIMENT) >= 0) {
            return "SELL";
        }

        return "WAIT";
    }

    public record StrategyResult(
            String strategy,
            String firstTimeframe,
            String firstDirection,
            String secondTimeframe,
            String secondDirection,
            boolean agreement,
            String direction,
            BigDecimal probability,
            String signal
    ) {}

    public record MultiTimeframeResult(
            String symbol,
            StrategyResult shortTerm,
            StrategyResult longTerm,
            BigDecimal longPercentage,
            BigDecimal shortPercentage,
            String sentimentProvider,
            OffsetDateTime sentimentTimestamp,
            boolean sentimentUsable,
            String reason
    ) {}
}
