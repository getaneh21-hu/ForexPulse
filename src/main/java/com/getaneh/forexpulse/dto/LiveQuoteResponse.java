
package com.getaneh.forexpulse.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record LiveQuoteResponse(
        String symbol,
        BigDecimal bid,
        BigDecimal ask,
        BigDecimal spread,
        BigDecimal bidSize,
        BigDecimal askSize,
        OffsetDateTime quoteTime,
        OffsetDateTime retrievedAt
) {}
