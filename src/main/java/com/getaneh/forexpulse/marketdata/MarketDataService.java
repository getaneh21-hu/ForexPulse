
package com.getaneh.forexpulse.marketdata;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.MarketPrice;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.MarketPriceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
public class MarketDataService {

    private static final List<String> SUPPORTED_TIMEFRAMES =
            List.of("15M", "1H", "4H", "1D");

    private final InstrumentRepository instrumentRepository;
    private final MarketPriceRepository marketPriceRepository;

    public MarketDataService(
            InstrumentRepository instrumentRepository,
            MarketPriceRepository marketPriceRepository) {
        this.instrumentRepository = instrumentRepository;
        this.marketPriceRepository = marketPriceRepository;
    }

    @Transactional(readOnly = true)
    public List<MarketPrice> getCandles(String symbol, String timeframe) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Symbol is required.");
        }

        if (timeframe == null || timeframe.isBlank()) {
            throw new IllegalArgumentException("Timeframe is required.");
        }

        String normalizedSymbol =
                symbol.trim().toUpperCase(Locale.ROOT);
        String normalizedTimeframe =
                timeframe.trim().toUpperCase(Locale.ROOT);

        if (!SUPPORTED_TIMEFRAMES.contains(normalizedTimeframe)) {
            throw new IllegalArgumentException(
                    "Timeframe must be 15M, 1H, 4H, or 1D.");
        }

        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(normalizedSymbol)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Instrument not found: " + normalizedSymbol));

        return marketPriceRepository
                .findByInstrumentAndTimeframeOrderByCandleTimeDesc(
                        instrument, normalizedTimeframe);
    }
}
