package com.getaneh.forexpulse.dto;

public record InstrumentResponse(
        Long id,
        String symbol,
        String displayName,
        String baseCurrency,
        String quoteCurrency,
        String assetClass,
        Boolean active
) {}
