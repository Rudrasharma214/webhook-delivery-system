package com.webhookdelivery.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class HttpClientConfig {

    /** HTTP/1.1 only (no h2c upgrade on cleartext URLs); redirects are not followed. */
    @Bean
    public HttpClient httpClient(@Value("${webhook.delivery.connect-timeout-ms}") long connectTimeoutMs) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();
    }
}
