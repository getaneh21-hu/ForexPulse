
package com.getaneh.forexpulse.marketdata;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class SiftingIoMarketDataClientTest {

    private HttpServer server;
    private SiftingIoMarketDataClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        server.start();

        String baseUrl = "http://127.0.0.1:"
                + server.getAddress().getPort();

        client = new SiftingIoMarketDataClient(
                baseUrl,
                "test-api-key"
        );
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void shouldRetrieveMultiplePagesSuccessfully() {

        server.createContext("/v1/hist/commodities/XAUUSD/bars",
                exchange -> {

                    String query = exchange.getRequestURI().getRawQuery();

                    if (query != null && query.contains("cursor=page2")) {
                        respond(exchange, 200, """
                                {
                                  "data": [
                                    {
                                      "t": 1797897600000,
                                      "o": 2650.00,
                                      "h": 2660.00,
                                      "l": 2640.00,
                                      "c": 2655.00,
                                      "v": null
                                    }
                                  ],
                                  "meta": {
                                    "as_of": "2026-12-22T00:00:00Z",
                                    "symbol": "XAUUSD",
                                    "interval": "15m",
                                    "next_cursor": null
                                  }
                                }
                                """);
                    } else {
                        respond(exchange, 200, """
                                {
                                  "data": [
                                    {
                                      "t": 1797896700000,
                                      "o": 2640.00,
                                      "h": 2650.00,
                                      "l": 2630.00,
                                      "c": 2645.00,
                                      "v": null
                                    }
                                  ],
                                  "meta": {
                                    "as_of": "2026-12-22T00:00:00Z",
                                    "symbol": "XAUUSD",
                                    "interval": "15m",
                                    "next_cursor": "page2"
                                  }
                                }
                                """);
                    }
                });

        SiftingIoBarsResponse response = importBars();

        assertNotNull(response);
        assertEquals(2, response.data().size());
        assertEquals("XAUUSD", response.meta().symbol());
        assertEquals("15m", response.meta().interval());
        assertNull(response.meta().next_cursor());
    }

    @Test
    void shouldRejectRepeatedPaginationCursor() {

        server.createContext("/v1/hist/commodities/XAUUSD/bars",
                exchange -> respond(exchange, 200, """
                        {
                          "data": [
                            {
                              "t": 1797896700000,
                              "o": 2640.00,
                              "h": 2650.00,
                              "l": 2630.00,
                              "c": 2645.00,
                              "v": null
                            }
                          ],
                          "meta": {
                            "as_of": "2026-12-22T00:00:00Z",
                            "symbol": "XAUUSD",
                            "interval": "15m",
                            "next_cursor": "repeated"
                          }
                        }
                        """));

        assertThrows(
                IllegalStateException.class,
                this::importBars
        );
    }

    @Test
    void shouldRejectEmptyPageWithNextCursor() {

        server.createContext("/v1/hist/commodities/XAUUSD/bars",
                exchange -> respond(exchange, 200, """
                        {
                          "data": [],
                          "meta": {
                            "as_of": "2026-12-22T00:00:00Z",
                            "symbol": "XAUUSD",
                            "interval": "15m",
                            "next_cursor": "page2"
                          }
                        }
                        """));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                this::importBars
        );

        assertTrue(exception.getMessage().contains("empty page"));
    }

    @Test
    void shouldRejectPageExceedingRequestedLimit() {

        String candles = IntStream.range(0, 2001)
                .mapToObj(i -> """
                        {
                          "t": 1797896700000,
                          "o": 2640.00,
                          "h": 2650.00,
                          "l": 2630.00,
                          "c": 2645.00,
                          "v": null
                        }
                        """)
                .collect(Collectors.joining(","));

        String response = """
                {
                  "data": [%s],
                  "meta": {
                    "as_of": "2026-12-22T00:00:00Z",
                    "symbol": "XAUUSD",
                    "interval": "15m",
                    "next_cursor": null
                  }
                }
                """.formatted(candles);

        server.createContext("/v1/hist/commodities/XAUUSD/bars",
                exchange -> respond(exchange, 200, response));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                this::importBars
        );

        assertTrue(exception.getMessage().contains("page limit"));
    }

    @Test
    void shouldRejectDifferentInstrumentSymbol() {

        server.createContext("/v1/hist/commodities/XAUUSD/bars",
                exchange -> respond(exchange, 200, """
                        {
                          "data": [],
                          "meta": {
                            "as_of": "2026-12-22T00:00:00Z",
                            "symbol": "EURUSD",
                            "interval": "15m",
                            "next_cursor": null
                          }
                        }
                        """));

        assertThrows(
                IllegalStateException.class,
                this::importBars
        );
    }

    @Test
    void shouldRejectDifferentCandleInterval() {

        server.createContext("/v1/hist/commodities/XAUUSD/bars",
                exchange -> respond(exchange, 200, """
                        {
                          "data": [],
                          "meta": {
                            "as_of": "2026-12-22T00:00:00Z",
                            "symbol": "XAUUSD",
                            "interval": "1h",
                            "next_cursor": null
                          }
                        }
                        """));

        assertThrows(
                IllegalStateException.class,
                this::importBars
        );
    }

    @Test
    void shouldRejectHttpErrorResponse() {

        server.createContext("/v1/hist/commodities/XAUUSD/bars",
                exchange -> respond(
                        exchange,
                        500,
                        "Provider error"
                ));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                this::importBars
        );

        assertTrue(exception.getMessage().contains("HTTP 500"));
    }

    private SiftingIoBarsResponse importBars() {

        return client.getHistoricalBars(
                "XAU/USD",
                "METAL",
                "2026-12-21",
                "2026-12-22",
                "15m"
        );
    }

    private void respond(
            com.sun.net.httpserver.HttpExchange exchange,
            int status,
            String body) throws IOException {

        byte[] response = body.getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set(
                "Content-Type",
                "application/json"
        );

        exchange.sendResponseHeaders(status, response.length);

        try (var output = exchange.getResponseBody()) {
            output.write(response);
        }
    }
}
