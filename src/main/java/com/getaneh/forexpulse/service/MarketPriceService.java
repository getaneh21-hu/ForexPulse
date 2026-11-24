
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class MarketPriceService {

    private final MarketPriceRepository marketPriceRepository;
    private final InstrumentRepository instrumentRepository;

    public MarketPriceService(
            MarketPriceRepository marketPriceRepository,
            InstrumentRepository instrumentRepository) {
        this.marketPriceRepository = marketPriceRepository;
        this.instrumentRepository = instrumentRepository;
    }

    public List<MarketPrice> getAllMarketPrices() {
        return marketPriceRepository.findAll();
    }

    public MarketPrice getMarketPriceById(Long id) {
        return marketPriceRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Market price not found with ID: " + id));
    }

    public List<MarketPrice> getPricesByInstrument(String symbol) {
        Instrument instrument = getInstrumentBySymbol(symbol);
        return marketPriceRepository
                .findByInstrumentOrderByCandleTimeDesc(instrument);
    }

    // Get market prices and candles by currency pair and timeframe
    @Transactional(readOnly = true)
    public List<MarketPrice> getPricesByInstrumentAndTimeframe(
            String symbol, String timeframe) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Symbol is required.");
        }

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException("Timeframe is required.");
        }

        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!List.of("15M", "4H", "1D", "1W")
                .contains(normalizedTimeframe)) {
            throw new IllegalArgumentException(
                    "Timeframe must be 15M, 4H, 1D, or 1W.");
        }

        Instrument instrument = getInstrumentBySymbol(symbol.trim());

        return marketPriceRepository
                .findByInstrumentAndTimeframeOrderByCandleTimeDesc(
                        instrument, normalizedTimeframe);
    }

    public List<MarketPrice> getPricesByDateRange(
            String symbol, OffsetDateTime from, OffsetDateTime to) {

        if (from == null || to == null || from.isAfter(to)) {
            throw new IllegalArgumentException(
                    "Invalid market price date range.");
        }

        Instrument instrument = getInstrumentBySymbol(symbol);

        return marketPriceRepository
                .findByInstrumentAndCandleTimeBetweenOrderByCandleTimeAsc(
                        instrument, from, to);
    }

    @Transactional
    public MarketPrice createMarketPrice(MarketPrice marketPrice) {
        if (marketPrice.getId() != null) {
            throw new IllegalArgumentException(
                    "A new market price must not contain an ID.");
        }

        return marketPriceRepository.save(marketPrice);
    }

    public void deleteMarketPrice(Long id) {
        MarketPrice marketPrice = getMarketPriceById(id);
        marketPriceRepository.delete(marketPrice);
    }

    private Instrument getInstrumentBySymbol(String symbol) {
        return instrumentRepository.findBySymbolIgnoreCase(symbol)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Instrument not found: " + symbol));
    }
}
