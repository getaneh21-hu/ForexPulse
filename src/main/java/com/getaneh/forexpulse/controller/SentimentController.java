
package com.getaneh.forexpulse.controller;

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
    public List<SentimentData> getAllSentimentData() {
        return sentimentService.getAllSentimentData();
    }

    // Get sentiment by currency pair
    @GetMapping("/instrument/{symbol}")
    public List<SentimentData> getSentimentByInstrument(
            @PathVariable String symbol) {
        return sentimentService.getSentimentByInstrument(symbol);
    }

    // Get latest sentiment for a currency pair
    @GetMapping("/latest/{symbol}")
    public SentimentData getLatestSentiment(
            @PathVariable String symbol) {
        return sentimentService.getLatestSentiment(symbol);
    }

    // Add a sentiment record
    @PostMapping
    public ResponseEntity<SentimentData> createSentiment(
            @Valid @RequestBody SentimentData sentimentData) {

        SentimentData created =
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
