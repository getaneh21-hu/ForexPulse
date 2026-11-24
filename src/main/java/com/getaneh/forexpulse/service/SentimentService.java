
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.dto.SentimentDataResponse;
import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.SentimentData;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.SentimentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    @Transactional(readOnly = true)
    public List<SentimentDataResponse> getAllSentimentData() {
        return sentimentRepository.findAll()
                .stream()
                .map(SentimentDataResponse::from)
                .toList();
    }

    // Get sentiment records for a currency pair
    @Transactional(readOnly = true)
    public List<SentimentDataResponse> getSentimentByInstrument(String symbol) {
        Instrument instrument = getInstrumentBySymbol(symbol);

        return sentimentRepository
                .findByInstrumentOrderBySourceTimestampDesc(instrument)
                .stream()
                .map(SentimentDataResponse::from)
                .toList();
    }

    // Get the latest sentiment record for a currency pair
    @Transactional(readOnly = true)
    public SentimentDataResponse getLatestSentiment(String symbol) {
        Instrument instrument = getInstrumentBySymbol(symbol);

        SentimentData sentimentData = sentimentRepository
                .findFirstByInstrumentOrderBySourceTimestampDesc(instrument)
                .orElseThrow(() ->
                        new RuntimeException(
                                "No sentiment data found for instrument: " + symbol));

        return SentimentDataResponse.from(sentimentData);
    }

    // Save sentiment data received from a provider
    @Transactional
    public SentimentDataResponse createSentiment(SentimentData sentimentData) {
        if (sentimentData.getId() != null) {
            throw new IllegalArgumentException(
                    "New sentiment data must not contain an ID.");
        }

        SentimentData saved = sentimentRepository.save(sentimentData);

        return SentimentDataResponse.from(saved);
    }

    // Delete an incorrect sentiment record
    @Transactional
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
