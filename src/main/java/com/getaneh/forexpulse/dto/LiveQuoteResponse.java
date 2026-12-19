
package com.getaneh.forexpulse.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Duration;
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
) {

    private static final long MAX_QUOTE_AGE_SECONDS = 300;
    private static final long FUTURE_TIMESTAMP_TOLERANCE_SECONDS = 30;

    @JsonProperty("status")
    public String status() {

        if (quoteTime == null) {
            return "UNAVAILABLE";
        }

        long ageSeconds = Duration.between(
                quoteTime,
                OffsetDateTime.now(quoteTime.getOffset())
        ).getSeconds();

        if (ageSeconds < -FUTURE_TIMESTAMP_TOLERANCE_SECONDS
                || ageSeconds > MAX_QUOTE_AGE_SECONDS) {
            return "STALE";
        }

        return "LIVE";
    }
}
