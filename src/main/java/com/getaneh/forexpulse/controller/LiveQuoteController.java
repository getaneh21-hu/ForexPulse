package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.dto.LiveQuoteResponse;
import com.getaneh.forexpulse.service.LiveQuoteService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/live-quotes")
public class LiveQuoteController {

    private final LiveQuoteService liveQuoteService;

    public LiveQuoteController(LiveQuoteService liveQuoteService) {
        this.liveQuoteService = liveQuoteService;
    }

    @GetMapping
    public List<LiveQuoteResponse> getAllLiveQuotes() {
        return liveQuoteService.getAllLiveQuotes();
    }
}
