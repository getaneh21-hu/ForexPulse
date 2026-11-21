
package com.getaneh.forexpulse.service;

import com.getaneh.forexpulse.entity.Instrument;
import com.getaneh.forexpulse.entity.VirtualTrade;
import com.getaneh.forexpulse.repository.InstrumentRepository;
import com.getaneh.forexpulse.repository.VirtualTradeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

@Service
public class VirtualTradeService {

    private final VirtualTradeRepository virtualTradeRepository;
    private final InstrumentRepository instrumentRepository;

    public VirtualTradeService(
            VirtualTradeRepository virtualTradeRepository,
            InstrumentRepository instrumentRepository) {
        this.virtualTradeRepository = virtualTradeRepository;
        this.instrumentRepository = instrumentRepository;
    }

    public List<VirtualTrade> getAllTrades() {
        return virtualTradeRepository.findAll();
    }

    public List<VirtualTrade> getOpenTrades() {
        return virtualTradeRepository
                .findByStatusOrderByOpenedAtDesc("OPEN");
    }

    public VirtualTrade getTradeById(Long id) {
        return virtualTradeRepository.findById(id)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Virtual trade not found with ID: " + id));
    }

    public List<VirtualTrade> getTradesByInstrument(String symbol) {
        Instrument instrument = instrumentRepository
                .findBySymbolIgnoreCase(symbol)
                .orElseThrow(() ->
                        new RuntimeException(
                                "Instrument not found: " + symbol));

        return virtualTradeRepository
                .findByInstrumentOrderByOpenedAtDesc(instrument);
    }

    @Transactional
    public VirtualTrade createTrade(VirtualTrade trade) {

        if (trade.getId() != null) {
            throw new IllegalArgumentException(
                    "A new trade must not contain an ID.");
        }

        if (trade.getInstrument() == null
                || trade.getInstrument().getId() == null) {
            throw new IllegalArgumentException(
                    "A valid instrument ID is required.");
        }

        Instrument instrument = instrumentRepository
                .findById(trade.getInstrument().getId())
                .orElseThrow(() ->
                        new RuntimeException("Instrument not found."));

        if (!Boolean.TRUE.equals(instrument.getActive())) {
            throw new IllegalArgumentException(
                    "Cannot open a trade for an inactive instrument.");
        }

        if (trade.getEntryPrice() == null
                || trade.getEntryPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "Entry price must be greater than zero.");
        }

        if (trade.getPositionSize() == null
                || trade.getPositionSize().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "Position size must be greater than zero.");
        }

        if (trade.getDirection() == null
                || (!trade.getDirection().equalsIgnoreCase("BUY")
                && !trade.getDirection().equalsIgnoreCase("SELL"))) {
            throw new IllegalArgumentException(
                    "Trade direction must be BUY or SELL.");
        }

        String direction = trade.getDirection().toUpperCase();
        BigDecimal entryPrice = trade.getEntryPrice();
        BigDecimal stopLoss = trade.getStopLoss();
        BigDecimal takeProfit = trade.getTakeProfit();

        if ("BUY".equals(direction)) {

            if (stopLoss != null
                    && stopLoss.compareTo(entryPrice) >= 0) {
                throw new IllegalArgumentException(
                        "BUY stop-loss must be below entry price.");
            }

            if (takeProfit != null
                    && takeProfit.compareTo(entryPrice) <= 0) {
                throw new IllegalArgumentException(
                        "BUY take-profit must be above entry price.");
            }

        } else {

            if (stopLoss != null
                    && stopLoss.compareTo(entryPrice) <= 0) {
                throw new IllegalArgumentException(
                        "SELL stop-loss must be above entry price.");
            }

            if (takeProfit != null
                    && takeProfit.compareTo(entryPrice) >= 0) {
                throw new IllegalArgumentException(
                        "SELL take-profit must be below entry price.");
            }
        }

        trade.setInstrument(instrument);
        trade.setDirection(direction);
        trade.setStatus("OPEN");
        trade.setOpenedAt(OffsetDateTime.now());
        trade.setClosedAt(null);
        trade.setExitPrice(null);
        trade.setProfitLoss(null);

        return virtualTradeRepository.save(trade);
    }

    @Transactional
    public VirtualTrade closeTrade(Long id, BigDecimal exitPrice) {

        VirtualTrade trade = getTradeById(id);

        if (!"OPEN".equalsIgnoreCase(trade.getStatus())) {
            throw new IllegalArgumentException(
                    "Only open trades can be closed.");
        }

        if (exitPrice == null
                || exitPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "Exit price must be greater than zero.");
        }

        BigDecimal difference;

        if ("BUY".equalsIgnoreCase(trade.getDirection())) {
            difference = exitPrice.subtract(trade.getEntryPrice());
        } else {
            difference = trade.getEntryPrice().subtract(exitPrice);
        }

        BigDecimal profitLoss =
                difference.multiply(trade.getPositionSize());

        trade.setExitPrice(exitPrice);
        trade.setProfitLoss(profitLoss);
        trade.setStatus("CLOSED");
        trade.setClosedAt(OffsetDateTime.now());

        return virtualTradeRepository.save(trade);
    }

    @Transactional
    public void cancelTrade(Long id) {

        VirtualTrade trade = getTradeById(id);

        if (!"OPEN".equalsIgnoreCase(trade.getStatus())) {
            throw new IllegalArgumentException(
                    "Only open trades can be cancelled.");
        }

        trade.setStatus("CANCELLED");

        virtualTradeRepository.save(trade);
    }
}
