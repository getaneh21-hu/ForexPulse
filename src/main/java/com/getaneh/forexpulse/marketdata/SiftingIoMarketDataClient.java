
package com.getaneh.forexpulse.marketdata;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.GZIPInputStream;

@Component
public class SiftingIoMarketDataClient {

    private static final Logger log =
            LoggerFactory.getLogger(SiftingIoMarketDataClient.class);

    private static final int PAGE_LIMIT = 2000;

    /*
     * Safety limit to prevent an unbounded pagination loop
     * if the provider keeps returning new cursors.
     */
    private static final int MAX_PAGES = 1000;

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiKey;

    public SiftingIoMarketDataClient(
            @Value("${siftingio.base-url}") String baseUrl,
            @Value("${siftingio.api-key}") String apiKey) {

        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException(
                    "SiftingIO base URL is not configured.");
        }

        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.apiKey = apiKey;
        this.objectMapper = new ObjectMapper();

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    public SiftingIoBarsResponse getHistoricalBars(
            String pair,
            String assetClass,
            String start,
            String end,
            String interval) {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "SiftingIO API key is not configured.");
        }

        if (pair == null || pair.isBlank()) {
            throw new IllegalArgumentException(
                    "Instrument symbol is required.");
        }

        if (interval == null || interval.isBlank()) {
            throw new IllegalArgumentException(
                    "Historical candle interval is required.");
        }

        if (start == null || start.isBlank()
                || end == null || end.isBlank()) {
            throw new IllegalArgumentException(
                    "Historical candle date range is required.");
        }

        String normalizedAssetClass =
                assetClass == null
                        ? ""
                        : assetClass.trim().toUpperCase(Locale.ROOT);

        String providerPath;

        switch (normalizedAssetClass) {
            case "FOREX" ->
                    providerPath = "/v1/hist/forex/";

            case "METAL" ->
                    providerPath = "/v1/hist/commodities/";

            default -> throw new IllegalArgumentException(
                    "Unsupported asset class for SiftingIO: "
                            + normalizedAssetClass);
        }

        String normalizedPair = normalizeSymbol(pair);
        String normalizedInterval = normalizeInterval(interval);

        List<SiftingIoCandle> allCandles = new ArrayList<>();
        Set<String> usedCursors = new HashSet<>();

        String cursor = null;
        SiftingIoBarsResponse.Meta finalMeta = null;

        int pageNumber = 0;

        do {
            String url = buildUrl(
                    providerPath,
                    normalizedPair,
                    start,
                    end,
                    normalizedInterval,
                    cursor
            );

            log.info(
                    "SiftingIO historical request: assetClass={}, pair={}, interval={}, start={}, end={}, page={}",
                    normalizedAssetClass,
                    normalizedPair,
                    normalizedInterval,
                    start,
                    end,
                    pageNumber + 1
            );

            SiftingIoBarsResponse page = sendRequest(url);

            if (page == null
                    || page.data() == null
                    || page.meta() == null) {

                throw new IllegalStateException(
                        "SiftingIO returned an invalid historical response.");
            }

            pageNumber++;

            if (pageNumber > MAX_PAGES) {
                throw new IllegalStateException(
                        "SiftingIO exceeded the maximum pagination page limit.");
            }

            validateResponseMetadata(
                    page.meta(),
                    normalizedPair,
                    normalizedInterval,
                    pageNumber
            );

            if (page.data().size() > PAGE_LIMIT) {
                throw new IllegalStateException(
                        "SiftingIO returned more candles than the requested page limit. "
                                + "Page=" + pageNumber
                                + ", candles=" + page.data().size()
                                + ", limit=" + PAGE_LIMIT);
            }

            String nextCursor = page.meta().next_cursor();

            boolean hasNextPage =
                    nextCursor != null && !nextCursor.isBlank();

            /*
             * An empty terminal response is allowed because a valid
             * historical date range may contain no available candles.
             *
             * An empty page with another cursor is rejected because
             * it indicates suspicious or incomplete pagination.
             */
            if (page.data().isEmpty() && hasNextPage) {
                throw new IllegalStateException(
                        "SiftingIO returned an empty page with another pagination cursor. "
                                + "Page=" + pageNumber);
            }

            log.info(
                    "SiftingIO response metadata validated: symbol={}, interval={}, page={}, candleCount={}",
                    page.meta().symbol(),
                    page.meta().interval(),
                    pageNumber,
                    page.data().size()
            );

            /*
             * Duplicate timestamp and conflicting candle detection
             * remains in MarketPriceIngestionService, which processes
             * the complete result across all pages.
             */
            allCandles.addAll(page.data());

            finalMeta = page.meta();
            cursor = nextCursor;

            log.info(
                    "SiftingIO historical page retrieved: assetClass={}, pair={}, interval={}, page={}, candles={}, hasNextPage={}",
                    normalizedAssetClass,
                    normalizedPair,
                    normalizedInterval,
                    pageNumber,
                    page.data().size(),
                    hasNextPage
            );

            if (hasNextPage) {

                if (!usedCursors.add(cursor)) {
                    throw new IllegalStateException(
                            "SiftingIO returned a repeated pagination cursor.");
                }

                if (pageNumber >= MAX_PAGES) {
                    throw new IllegalStateException(
                            "SiftingIO exceeded the maximum pagination page limit of "
                                    + MAX_PAGES + ".");
                }
            }

        } while (cursor != null && !cursor.isBlank());

        if (finalMeta == null) {
            throw new IllegalStateException(
                    "SiftingIO returned no pagination metadata.");
        }

        log.info(
                "SiftingIO pagination completed: assetClass={}, pair={}, interval={}, pages={}, totalCandles={}",
                normalizedAssetClass,
                normalizedPair,
                normalizedInterval,
                pageNumber,
                allCandles.size()
        );

        return new SiftingIoBarsResponse(
                allCandles,
                new SiftingIoBarsResponse.Meta(
                        finalMeta.as_of(),
                        finalMeta.symbol(),
                        finalMeta.interval(),
                        null
                )
        );
    }

    private void validateResponseMetadata(
            SiftingIoBarsResponse.Meta meta,
            String requestedSymbol,
            String requestedInterval,
            int pageNumber) {

        if (meta.symbol() == null || meta.symbol().isBlank()) {
            throw new IllegalStateException(
                    "SiftingIO response is missing its symbol metadata. "
                            + "Page=" + pageNumber);
        }

        if (meta.interval() == null || meta.interval().isBlank()) {
            throw new IllegalStateException(
                    "SiftingIO response is missing its interval metadata. "
                            + "Page=" + pageNumber);
        }

        String returnedSymbol = normalizeSymbol(meta.symbol());

        if (!requestedSymbol.equals(returnedSymbol)) {
            throw new IllegalStateException(
                    "SiftingIO returned a different instrument symbol. "
                            + "Requested=" + requestedSymbol
                            + ", returned=" + returnedSymbol
                            + ", page=" + pageNumber);
        }

        String returnedInterval = normalizeInterval(meta.interval());

        if (!requestedInterval.equals(returnedInterval)) {
            throw new IllegalStateException(
                    "SiftingIO returned a different candle interval. "
                            + "Requested=" + requestedInterval
                            + ", returned=" + returnedInterval
                            + ", page=" + pageNumber);
        }
    }

    private String normalizeSymbol(String symbol) {

        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException(
                    "SiftingIO instrument symbol is required.");
        }

        return symbol.replace("/", "")
                .trim()
                .toUpperCase(Locale.ROOT);
    }

    private String normalizeInterval(String interval) {

        if (interval == null || interval.isBlank()) {
            throw new IllegalArgumentException(
                    "SiftingIO candle interval is required.");
        }

        String normalized =
                interval.trim().toLowerCase(Locale.ROOT);

        if (!normalized.equals("15m")
                && !normalized.equals("1h")) {

            throw new IllegalArgumentException(
                    "Unsupported SiftingIO interval: " + interval);
        }

        return normalized;
    }

    private String buildUrl(
            String providerPath,
            String pair,
            String start,
            String end,
            String interval,
            String cursor) {

        StringBuilder url = new StringBuilder(
                baseUrl
                        + providerPath
                        + encode(pair)
                        + "/bars?start="
                        + encode(start)
                        + "&end="
                        + encode(end)
                        + "&interval="
                        + encode(interval)
                        + "&limit="
                        + PAGE_LIMIT
        );

        if (cursor != null && !cursor.isBlank()) {
            url.append("&cursor=").append(encode(cursor));
        }

        return url.toString();
    }

    private SiftingIoBarsResponse sendRequest(String url) {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("X-API-Key", apiKey)
                .header("Accept-Encoding", "gzip")
                .GET()
                .build();

        try {
            HttpResponse<byte[]> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofByteArray()
            );

            if (response.statusCode() < 200
                    || response.statusCode() >= 300) {

                throw new IllegalStateException(
                        "SiftingIO request failed. HTTP "
                                + response.statusCode());
            }

            byte[] responseBody = response.body();

            if ("gzip".equalsIgnoreCase(
                    response.headers()
                            .firstValue("Content-Encoding")
                            .orElse(""))) {

                responseBody = decompress(responseBody);
            }

            return objectMapper.readValue(
                    responseBody,
                    SiftingIoBarsResponse.class
            );

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "SiftingIO request was interrupted.", e
            );

        } catch (IOException e) {
            throw new IllegalStateException(
                    "Could not retrieve historical market data.", e
            );
        }
    }

    private String encode(String value) {
        return URLEncoder.encode(
                value,
                StandardCharsets.UTF_8
        );
    }

    private byte[] decompress(byte[] compressed)
            throws IOException {

        try (GZIPInputStream gzip = new GZIPInputStream(
                new ByteArrayInputStream(compressed))) {

            return gzip.readAllBytes();
        }
    }
}
