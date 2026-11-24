
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.dto.SentimentDataResponse;
import com.getaneh.forexpulse.entity.SentimentData;
import com.getaneh.forexpulse.service.SentimentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/sentiment")
public class SentimentController {

    private final SentimentService sentimentService;

    public SentimentController(SentimentService sentimentService) {
        this.sentimentService = sentimentService;
    }

    // Get all sentiment records
    @GetMapping
    public List<SentimentDataResponse> getAllSentimentData() {
        return sentimentService.getAllSentimentData();
    }

    // Get sentiment using a query parameter
@GetMapping("/instrument")
public List<SentimentDataResponse> getSentimentByInstrumentQuery(
        @RequestParam String symbol) {
    return sentimentService.getSentimentByInstrument(symbol);
}
    // Get sentiment by currency pair
    @GetMapping("/instrument/{symbol}")
    public List<SentimentDataResponse> getSentimentByInstrument(
            @PathVariable String symbol) {
        return sentimentService.getSentimentByInstrument(symbol);
    }

    // Get latest sentiment for a currency pair
    @GetMapping("/latest/{symbol}")
    public SentimentDataResponse getLatestSentiment(
            @PathVariable String symbol) {
        return sentimentService.getLatestSentiment(symbol);
    }

    // Add a sentiment record
    @PostMapping
    public ResponseEntity<SentimentDataResponse> createSentiment(
            @Valid @RequestBody SentimentData sentimentData) {

        SentimentDataResponse created =
                sentimentService.createSentiment(sentimentData);

        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    // Delete an incorrect sentiment record
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteSentiment(
            @PathVariable Long id) {

        sentimentService.deleteSentiment(id);

        return ResponseEntity.noContent().build();
    }
}
