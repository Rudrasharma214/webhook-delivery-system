package com.webhookdelivery.client;

import com.webhookdelivery.util.HmacUtil;
import com.webhookdelivery.util.NetworkAddresses;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class WebhookHttpClient {

    private final HttpClient httpClient;
    private final Duration readTimeout;
    private final boolean allowPrivateUrls;

    public WebhookHttpClient(
            HttpClient httpClient,
            @Value("${webhook.delivery.read-timeout-ms}") long readTimeoutMs,
            @Value("${webhook.delivery.allow-private-urls}") boolean allowPrivateUrls) {
        this.httpClient = httpClient;
        this.readTimeout = Duration.ofMillis(readTimeoutMs);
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
                    .timeout(readTimeout)
                    .header("Content-Type", "application/json")
                    .header("X-Webhook-Delivery-Id", deliveryId.toString())
                    .header("X-Webhook-Timestamp", timestamp)
                    .header("X-Webhook-Signature", HmacUtil.sign(secret, timestamp, body))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            return new WebhookHttpResponse(response.statusCode(), response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while delivering webhook", e);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid webhook URL: " + url, e);
        }
    }
}
