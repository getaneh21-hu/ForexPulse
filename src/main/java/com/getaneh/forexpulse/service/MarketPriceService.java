
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.dto.MarketPriceResponse;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class MarketPriceService {

    private static final String TARGET_SYMBOL = "XAU/USD";

    private static final List<String> ALLOWED_TIMEFRAMES =
            List.of("15M", "1H", "4H", "1D");

    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 200;

    private final MarketPriceRepository marketPriceRepository;
    private final InstrumentRepository instrumentRepository;

    public MarketPriceService(
            MarketPriceRepository marketPriceRepository,
            InstrumentRepository instrumentRepository) {

        this.marketPriceRepository = marketPriceRepository;
        this.instrumentRepository = instrumentRepository;
    }

    @Transactional(readOnly = true)
    public List<MarketPriceResponse> getAllMarketPriceResponses() {

        Instrument gold = getInstrumentBySymbol(TARGET_SYMBOL);

        return marketPriceRepository
                .findByInstrumentOrderByCandleTimeDesc(
                        gold, defaultPageable())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public MarketPriceResponse getMarketPriceResponseById(Long id) {

        MarketPrice marketPrice = marketPriceRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Market price not found with ID: " + id));

        validateGoldInstrument(marketPrice.getInstrument());

        return toResponse(marketPrice);
    }

    @Transactional(readOnly = true)
    public List<MarketPriceResponse> getMarketPriceResponsesByInstrument(
            String symbol) {

        Instrument instrument = getInstrumentBySymbol(symbol);

        return marketPriceRepository
                .findByInstrumentOrderByCandleTimeDesc(
                        instrument, defaultPageable())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MarketPriceResponse>
    getMarketPriceResponsesByInstrumentAndTimeframe(
            String symbol, String timeframe) {

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException(
                    "Timeframe is required.");
        }

        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!ALLOWED_TIMEFRAMES.contains(normalizedTimeframe)) {
            throw new IllegalArgumentException(
                    "Timeframe must be 15M, 1H, 4H, or 1D.");
        }

        Instrument instrument = getInstrumentBySymbol(symbol);

        return marketPriceRepository
                .findByInstrumentAndTimeframeOrderByCandleTimeDesc(
                        instrument,
                        normalizedTimeframe,
                        defaultPageable())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MarketPriceResponse> getMarketPriceResponsesByDateRange(
            String symbol,
            OffsetDateTime from,
            OffsetDateTime to) {

        if (from == null || to == null || from.isAfter(to)) {
            throw new IllegalArgumentException(
                    "Invalid market price date range.");
        }

        Instrument instrument = getInstrumentBySymbol(symbol);

        return marketPriceRepository
                .findByInstrumentAndCandleTimeBetweenOrderByCandleTimeAsc(
                        instrument,
                        from,
                        to,
                        defaultPageable())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public MarketPriceResponse createMarketPriceResponse(
            MarketPrice marketPrice) {

        if (marketPrice.getId() != null) {
            throw new IllegalArgumentException(
                    "A new market price must not contain an ID.");
        }

        MarketPrice saved = marketPriceRepository.save(marketPrice);

        return toResponse(saved);
    }

    @Transactional
    public void deleteMarketPrice(Long id) {

        MarketPrice marketPrice = marketPriceRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Market price not found with ID: " + id));

        marketPriceRepository.delete(marketPrice);
    }

    private Pageable defaultPageable() {
                return PageRequest.of(0, Math.min(DEFAULT_LIMIT, MAX_LIMIT));
    }

    private void validateGoldInstrument(Instrument instrument) {

        if (!TARGET_SYMBOL.equalsIgnoreCase(instrument.getSymbol())) {
            throw new IllegalArgumentException(
                    "Only XAU/USD (Gold) is enabled for current testing.");
        }
    }

    private MarketPriceResponse toResponse(MarketPrice marketPrice) {

        Instrument instrument = marketPrice.getInstrument();
        var dataSource = marketPrice.getDataSource();

        return new MarketPriceResponse(
                marketPrice.getId(),
                instrument.getId(),
                instrument.getSymbol(),
                instrument.getDisplayName(),
                dataSource.getId(),
                dataSource.getProviderKey(),
                dataSource.getDisplayName(),
                marketPrice.getTimeframe(),
                marketPrice.getCandleTime(),
                marketPrice.getOpen(),
                marketPrice.getHigh(),
                marketPrice.getLow(),
                marketPrice.getClose(),
                marketPrice.getVolume(),
                marketPrice.getSourceTimestamp(),
                marketPrice.getRetrievedAt()
        );
    }

    private Instrument getInstrumentBySymbol(String symbol) {

        if (symbol == null
                || !TARGET_SYMBOL.equalsIgnoreCase(symbol.trim())) {

            throw new IllegalArgumentException(
                    "Only XAU/USD (Gold) is enabled for current testing.");
        }

        return instrumentRepository.findBySymbolIgnoreCase(TARGET_SYMBOL)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Gold instrument not found."));
    }
}
