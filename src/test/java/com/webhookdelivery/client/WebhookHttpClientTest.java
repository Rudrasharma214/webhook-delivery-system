package com.webhookdelivery.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class WebhookHttpClientTest {

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final WebhookHttpClient client = new WebhookHttpClient(httpClient, 1000, true);
    private final ExecutorService serverThreads = Executors.newCachedThreadPool();
    private HttpServer server;

    @AfterEach
    void stop() {
        httpClient.shutdownNow();
        server.stop(0);
        serverThreads.shutdownNow();
    }

    @Test
    void smallResponseIsReturned() throws Exception {
        WebhookHttpResponse response = post(exchange -> {
            exchange.sendResponseHeaders(500, 4);
            exchange.getResponseBody().write("oops".getBytes());
        });

        assertEquals(500, response.statusCode());
        assertEquals("oops", response.body());
    }

    @Test
    void endlessResponseIsCutOff() throws Exception {
        WebhookHttpResponse response = post(exchange -> {
            exchange.sendResponseHeaders(200, 0);
            OutputStream out = exchange.getResponseBody();
            // Ends when the client closes the connection and the write fails.
            while (true) {
                out.write(new byte[8192]);
            }
        });

        assertEquals(200, response.statusCode());
        assertEquals(2048, response.body().length());
    }

    @Test
    void responseThatTricklesInRunsIntoTheDeadline() {
        assertTimeoutPreemptively(
                Duration.ofSeconds(4),
                () -> assertThrows(
                        HttpTimeoutException.class,
                        () -> post(exchange -> {
                            exchange.sendResponseHeaders(200, 100);
                            for (int i = 0; i < 100; i++) {
                                exchange.getResponseBody().write('x');
                                exchange.getResponseBody().flush();
                                pause();
                            }
                        })));
    }

    private WebhookHttpResponse post(HttpHandler receiver) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(serverThreads);
        server.createContext("/", exchange -> {
            try (exchange) {
                receiver.handle(exchange);
            }
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
        return client.post(url, "whsec_test", UUID.randomUUID(), "{}");
    }

    private static void pause() throws IOException {
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            throw new IOException(e);
        }
    }
}
