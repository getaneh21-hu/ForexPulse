
package com.getaneh.forexpulse.controller;

import com.getaneh.forexpulse.entity.VirtualTrade;
import com.getaneh.forexpulse.service.VirtualTradeService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/virtual-trades")
public class VirtualTradeController {

    private final VirtualTradeService virtualTradeService;

    public VirtualTradeController(VirtualTradeService virtualTradeService) {
        this.virtualTradeService = virtualTradeService;
    }

    // Get all virtual trades
    @GetMapping
    public List<VirtualTrade> getAllTrades() {
        return virtualTradeService.getAllTrades();
    }

    // Get all open trades
    @GetMapping("/open")
    public List<VirtualTrade> getOpenTrades() {
        return virtualTradeService.getOpenTrades();
    }

    // Get a trade by ID
    @GetMapping("/{id}")
    public VirtualTrade getTradeById(@PathVariable Long id) {
        return virtualTradeService.getTradeById(id);
    }

    // Get trades for a currency pair
    @GetMapping("/instrument/{symbol}")
    public List<VirtualTrade> getTradesByInstrument(
            @PathVariable String symbol) {
        return virtualTradeService.getTradesByInstrument(symbol);
    }

    // Open a new virtual trade
    @PostMapping
    public ResponseEntity<VirtualTrade> createTrade(
            @Valid @RequestBody VirtualTrade trade) {

        VirtualTrade createdTrade =
                virtualTradeService.createTrade(trade);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(createdTrade);
    }

    // Close an open trade
    @PatchMapping("/{id}/close")
    public VirtualTrade closeTrade(
            @PathVariable Long id,
            @RequestParam BigDecimal exitPrice) {

        return virtualTradeService.closeTrade(id, exitPrice);
    }

    // Cancel an open trade while preserving its history
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> cancelTrade(@PathVariable Long id) {

        virtualTradeService.cancelTrade(id);

        return ResponseEntity.noContent().build();
    }
}
