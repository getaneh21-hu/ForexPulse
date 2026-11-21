
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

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

    // Get all market prices
    public List<MarketPrice> getAllMarketPrices() {
        return marketPriceRepository.findAll();
    }

    // Get a market price by ID
    public MarketPrice getMarketPriceById(Long id) {
        return marketPriceRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException("Market price not found with ID: " + id));
    }

    // Get market prices by currency pair
    public List<MarketPrice> getPricesByInstrument(String symbol) {
        Instrument instrument = getInstrumentBySymbol(symbol);
        return marketPriceRepository.findByInstrumentOrderByCandleTimeDesc(instrument);
    }

    // Get market prices by currency pair and timeframe
    public List<MarketPrice> getPricesByInstrumentAndTimeframe(
            String symbol, String timeframe) {

        Instrument instrument = getInstrumentBySymbol(symbol);

        return marketPriceRepository
                .findByInstrumentAndTimeframeOrderByCandleTimeDesc(
                        instrument, timeframe.toUpperCase());
    }

    // Get market prices within a date range
    public List<MarketPrice> getPricesByDateRange(
            String symbol, OffsetDateTime from, OffsetDateTime to) {

        if (from == null || to == null || from.isAfter(to)) {
            throw new IllegalArgumentException("Invalid market price date range.");
        }

        Instrument instrument = getInstrumentBySymbol(symbol);

        return marketPriceRepository
                .findByInstrumentAndCandleTimeBetweenOrderByCandleTimeAsc(
                        instrument, from, to);
    }

    // Save market price data received from a provider
    @Transactional
    public MarketPrice createMarketPrice(MarketPrice marketPrice) {
        if (marketPrice.getId() != null) {
            throw new IllegalArgumentException(
                    "A new market price must not contain an ID.");
        }

        return marketPriceRepository.save(marketPrice);
    }

    // Delete an incorrect market price record
    public void deleteMarketPrice(Long id) {
        MarketPrice marketPrice = getMarketPriceById(id);
        marketPriceRepository.delete(marketPrice);
    }

    // Find an instrument by its symbol
    private Instrument getInstrumentBySymbol(String symbol) {
        return instrumentRepository.findBySymbolIgnoreCase(symbol)
                .orElseThrow(() ->
                        new RuntimeException("Instrument not found: " + symbol));
    }
}
