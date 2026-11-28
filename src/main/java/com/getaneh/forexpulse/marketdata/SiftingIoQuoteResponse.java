package com.getaneh.forexpulse.marketdata;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SiftingIoQuoteResponse(

        @JsonProperty("s")
        String symbol,

        @JsonProperty("b")
        BigDecimal bid,

        @JsonProperty("B")
        BigDecimal bidSize,

        @JsonProperty("a")
        BigDecimal ask,

        @JsonProperty("A")
        BigDecimal askSize,

        @JsonProperty("t")
        long timestamp

) {
}
