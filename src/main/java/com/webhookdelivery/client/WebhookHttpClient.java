package com.webhookdelivery.client;

import com.webhookdelivery.util.HmacUtil;
import com.webhookdelivery.util.NetworkAddresses;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class WebhookHttpClient {

    // Only the start of a response is kept, for the error message in the delivery log.
    private static final int MAX_RESPONSE_BYTES = 2048;

    private final HttpClient httpClient;
    private final Duration timeout;
    private final boolean allowPrivateUrls;

    public WebhookHttpClient(
            HttpClient httpClient,
            @Value("${webhook.delivery.read-timeout-ms}") long readTimeoutMs,
            @Value("${webhook.delivery.allow-private-urls}") boolean allowPrivateUrls) {
        this.httpClient = httpClient;
        this.timeout = Duration.ofMillis(readTimeoutMs);
        this.allowPrivateUrls = allowPrivateUrls;
    }

    /** Any transport problem (connect/read timeout, refused, bad URL, interrupt) is thrown as IOException. */
    public WebhookHttpResponse post(String url, String secret, UUID deliveryId, String body) throws IOException {
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        try {
            URI uri = URI.create(url);
            // Checked on every attempt, because a host name can be pointed somewhere else after registration.
            if (!allowPrivateUrls && NetworkAddresses.isPrivateHost(uri.getHost())) {
                throw new IOException("Refused to call a private or local address: " + url);
            }
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .header("Content-Type", "application/json")
                    .header("X-Webhook-Delivery-Id", deliveryId.toString())
                    .header("X-Webhook-Timestamp", timestamp)
                    .header("X-Webhook-Signature", HmacUtil.sign(secret, timestamp, body))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = send(request);
            return new WebhookHttpResponse(response.statusCode(), response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while delivering webhook", e);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid webhook URL: " + url, e);
        }
    }

    // One deadline for the whole call: HttpRequest.timeout() would stop counting once the headers arrive.
    private HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<String>> call =
                httpClient.sendAsync(request, info -> new LimitedBodySubscriber(MAX_RESPONSE_BYTES));
        try {
            return call.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new HttpTimeoutException("No complete response within " + timeout.toMillis() + " ms");
        } catch (ExecutionException e) {
            throw e.getCause() instanceof IOException cause ? cause : new IOException(e.getCause());
        } finally {
            // Closes the connection if the call is still running; does nothing once it has finished.
            call.cancel(true);
        }
    }
}
