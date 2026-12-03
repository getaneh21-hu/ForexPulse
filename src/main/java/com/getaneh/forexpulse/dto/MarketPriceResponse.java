package com.getaneh.forexpulse.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record MarketPriceResponse(
        Long id,
        Long instrumentId,
        String instrumentSymbol,
        String instrumentDisplayName,
        Long dataSourceId,
        String providerKey,
        String dataSourceName,
        String timeframe,
        OffsetDateTime candleTime,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        BigDecimal volume,
        OffsetDateTime sourceTimestamp,
        OffsetDateTime retrievedAt
) {
}