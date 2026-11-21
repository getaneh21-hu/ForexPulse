
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.SentimentData;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.SentimentRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class SentimentService {

    private final SentimentRepository sentimentRepository;
    private final InstrumentRepository instrumentRepository;

    public SentimentService(
            SentimentRepository sentimentRepository,
            InstrumentRepository instrumentRepository) {
        this.sentimentRepository = sentimentRepository;
        this.instrumentRepository = instrumentRepository;
    }

    // Get all sentiment records
    public List<SentimentData> getAllSentimentData() {
        return sentimentRepository.findAll();
    }

    // Get sentiment records for a currency pair
    public List<SentimentData> getSentimentByInstrument(String symbol) {
        Instrument instrument = getInstrumentBySymbol(symbol);

        return sentimentRepository
                .findByInstrumentOrderBySourceTimestampDesc(instrument);
    }

    // Get the latest sentiment record for a currency pair
    public SentimentData getLatestSentiment(String symbol) {
        Instrument instrument = getInstrumentBySymbol(symbol);

        return sentimentRepository
                .findFirstByInstrumentOrderBySourceTimestampDesc(instrument)
                .orElseThrow(() ->
                        new RuntimeException(
                                "No sentiment data found for instrument: " + symbol));
    }

    // Save sentiment data received from a provider
    public SentimentData createSentiment(SentimentData sentimentData) {
        if (sentimentData.getId() != null) {
            throw new IllegalArgumentException(
                    "New sentiment data must not contain an ID.");
        }

        return sentimentRepository.save(sentimentData);
    }

    // Delete an incorrect sentiment record
    public void deleteSentiment(Long id) {
        SentimentData sentimentData = sentimentRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Sentiment data not found with ID: " + id));

        sentimentRepository.delete(sentimentData);
    }

    // Find an instrument by its symbol
    private Instrument getInstrumentBySymbol(String symbol) {
        return instrumentRepository.findBySymbolIgnoreCase(symbol)
                .orElseThrow(() ->
                        new RuntimeException("Instrument not found: " + symbol));
    }
}
