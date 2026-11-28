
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
import java.util.Set;
import java.util.zip.GZIPInputStream;

@Component
public class SiftingIoMarketDataClient {

    private static final Logger log =
            LoggerFactory.getLogger(SiftingIoMarketDataClient.class);

    private static final int PAGE_LIMIT = 2000;

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiKey;

    public SiftingIoMarketDataClient(
            @Value("${siftingio.base-url}") String baseUrl,
            @Value("${siftingio.api-key}") String apiKey) {

        this.objectMapper = new ObjectMapper();
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    public SiftingIoBarsResponse getHistoricalBars(
            String pair,
            String start,
            String end,
            String interval) {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "SiftingIO API key is not configured.");
        }

        List<SiftingIoCandle> allCandles = new ArrayList<>();
        Set<String> usedCursors = new HashSet<>();

        String cursor = null;
        SiftingIoBarsResponse.Meta finalMeta = null;

        int pageNumber = 0;

        do {
            String url = buildUrl(
                    pair, start, end, interval, cursor);

            SiftingIoBarsResponse page = sendRequest(url);

            if (page == null || page.data() == null
                    || page.meta() == null) {
                throw new IllegalStateException(
                        "SiftingIO returned an invalid historical response.");
            }

            pageNumber++;

            allCandles.addAll(page.data());
            finalMeta = page.meta();

            cursor = page.meta().next_cursor();

            boolean hasNextPage =
                    cursor != null && !cursor.isBlank();

            log.info(
                    "SiftingIO historical page retrieved: pair={}, interval={}, page={}, candles={}, hasNextPage={}",
                    pair,
                    interval,
                    pageNumber,
                    page.data().size(),
                    hasNextPage
            );

            if (hasNextPage && !usedCursors.add(cursor)) {
                throw new IllegalStateException(
                        "SiftingIO returned a repeated pagination cursor.");
            }

        } while (cursor != null && !cursor.isBlank());

        if (finalMeta == null) {
            throw new IllegalStateException(
                    "SiftingIO returned no pagination metadata.");
        }

        log.info(
                "SiftingIO pagination completed: pair={}, interval={}, pages={}, totalCandles={}",
                pair,
                interval,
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

    private String buildUrl(
            String pair,
            String start,
            String end,
            String interval,
            String cursor) {

        StringBuilder url = new StringBuilder(
                baseUrl
                        + "/v1/hist/forex/"
                        + encode(pair)
                        + "/bars?start="
                        + encode(start)
                        + "&end="
                        + encode(end)
                        + "&interval="
                        + encode(interval)
                        + "&limit="
                        + PAGE_LIMIT);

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
                    HttpResponse.BodyHandlers.ofByteArray());

            byte[] responseBody = response.body();

            if ("gzip".equalsIgnoreCase(
                    response.headers()
                            .firstValue("Content-Encoding")
                            .orElse(""))) {

                responseBody = decompress(responseBody);
            }

            if (response.statusCode() < 200
                    || response.statusCode() >= 300) {

                String errorBody = new String(
                        responseBody,
                        StandardCharsets.UTF_8);

                throw new IllegalStateException(
                        "SiftingIO request failed. HTTP "
                                + response.statusCode()
                                + ": " + errorBody);
            }

            return objectMapper.readValue(
                    responseBody,
                    SiftingIoBarsResponse.class);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "SiftingIO request was interrupted.", e);

        } catch (IOException e) {
            throw new IllegalStateException(
                    "Could not retrieve historical market data.", e);
        }
    }

    private String encode(String value) {
        return URLEncoder.encode(
                value,
                StandardCharsets.UTF_8);
    }

    private byte[] decompress(byte[] compressed)
            throws IOException {

        try (GZIPInputStream gzip = new GZIPInputStream(
                new ByteArrayInputStream(compressed))) {

            return gzip.readAllBytes();
        }
    }
}
