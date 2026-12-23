
package com.getaneh.forexpulse.marketdata;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

@Component
public class SiftingIoLiveQuoteClient {

    private static final Logger log =
            LoggerFactory.getLogger(SiftingIoLiveQuoteClient.class);

    private static final Duration MAX_QUOTE_AGE =
            Duration.ofSeconds(120);

    private static final Duration MAX_FUTURE_CLOCK_SKEW =
            Duration.ofSeconds(5);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiKey;

    public SiftingIoLiveQuoteClient(
            @Value("${siftingio.base-url}") String baseUrl,
            @Value("${siftingio.api-key}") String apiKey) {

        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.objectMapper = new ObjectMapper();

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    public SiftingIoQuoteResponse getLatestQuote(
            String symbol,
            String assetClass) {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "SiftingIO API key is not configured.");
        }

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        if (assetClass == null || assetClass.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument asset class is required.");
        }

        String normalizedSymbol =
                symbol.trim()
                        .toUpperCase(Locale.ROOT)
                        .replace("/", "");

        String category;

        if ("FOREX".equalsIgnoreCase(assetClass)) {
            category = "forex";
        } else if ("METAL".equalsIgnoreCase(assetClass)) {
            category = "commodities";
        } else {
            throw new IllegalArgumentException(
                    "Unsupported asset class: " + assetClass);
        }

        String normalizedBaseUrl = baseUrl.replaceAll("/+$", "");

        String url = normalizedBaseUrl
                + "/v1/last/quote/"
                + category
                + "/"
                + normalizedSymbol;

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("X-API-Key", apiKey)
                .header("Accept", "application/json")
                .GET()
                .build();

        try {
            HttpResponse<String> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() < 200
                    || response.statusCode() >= 300) {

                throw new IllegalStateException(
                        "SiftingIO live quote request failed. HTTP "
                                + response.statusCode());
            }

            SiftingIoQuoteResponse quote =
                    objectMapper.readValue(
                            response.body(),
                            SiftingIoQuoteResponse.class);

            validateQuote(quote, normalizedSymbol);

            return quote;

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "SiftingIO live quote request was interrupted.",
                    exception);

        } catch (IOException exception) {

            throw new IllegalStateException(
                    "Could not retrieve SiftingIO live quote.",
                    exception);

        } catch (RuntimeException exception) {

            log.warn(
                    "SiftingIO quote request failed for symbol={}: {}",
                    normalizedSymbol,
                    exception.getMessage());

            throw exception;
        }
    }

    private void validateQuote(
            SiftingIoQuoteResponse quote,
            String expectedSymbol) {

        validateQuote(quote, expectedSymbol, Instant.now());
    }

    // Package-private so tests in this package can supply a fixed time.
    void validateQuote(
            SiftingIoQuoteResponse quote,
            String expectedSymbol,
            Instant now) {

        if (quote == null) {
            throw new IllegalStateException(
                    "SiftingIO returned an empty quote.");
        }

        if (quote.symbol() == null
                || !expectedSymbol.equalsIgnoreCase(quote.symbol())) {

            throw new IllegalStateException(
                    "SiftingIO returned an unexpected symbol.");
        }

        BigDecimal bid = quote.bid();
        BigDecimal ask = quote.ask();

        if (bid == null || ask == null
                || bid.signum() <= 0
                || ask.signum() <= 0
                || ask.compareTo(bid) < 0) {

            throw new IllegalStateException(
                    "SiftingIO returned invalid bid/ask prices.");
        }

        if (quote.timestamp() <= 0) {
            throw new IllegalStateException(
                    "SiftingIO returned an invalid quote timestamp.");
        }

        Instant quoteTimestamp;

        try {
            quoteTimestamp = Instant.ofEpochMilli(quote.timestamp());
        } catch (RuntimeException exception) {
            throw new IllegalStateException(
                    "SiftingIO returned an invalid quote timestamp.",
                    exception);
        }

        if (quoteTimestamp.isAfter(
                now.plus(MAX_FUTURE_CLOCK_SKEW))) {

            throw new IllegalStateException(
                    "SiftingIO returned a future-dated quote. "
                            + "Quote timestamp=" + quoteTimestamp
                            + ", current time=" + now);
        }

        Instant oldestAllowed = now.minus(MAX_QUOTE_AGE);

        if (quoteTimestamp.isBefore(oldestAllowed)) {

            Duration quoteAge =
                    Duration.between(quoteTimestamp, now);

            throw new IllegalStateException(
                    "SiftingIO returned a stale quote. "
                            + "Quote age=" + quoteAge.toSeconds()
                            + " seconds, maximum allowed="
                            + MAX_QUOTE_AGE.toSeconds()
                            + " seconds.");
        }

        if (quote.bidSize() != null
                && quote.bidSize().signum() < 0) {

            throw new IllegalStateException(
                    "SiftingIO returned an invalid bid size.");
        }

        if (quote.askSize() != null
                && quote.askSize().signum() < 0) {

            throw new IllegalStateException(
                    "SiftingIO returned an invalid ask size.");
        }
    }
}
