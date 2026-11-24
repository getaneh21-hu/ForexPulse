
package com.getaneh.forexpulse.marketdata;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.zip.GZIPInputStream;

@Component
public class SiftingIoMarketDataClient {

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

        String url = baseUrl
                + "/v1/hist/forex/"
                + pair
                + "/bars?start="
                + encode(start)
                + "&end="
                + encode(end)
                + "&interval="
                + encode(interval);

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
