package com.webhookdelivery.config;

import com.webhookdelivery.util.RetryTiers;
import java.time.Duration;
import java.util.List;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaConfig {

    /** Several partitions, so a slow receiver only holds up the tenants that share its partition. */
    @Bean
    public NewTopic eventsTopic(
            @Value("${webhook.kafka.topics.events}") String topic,
            @Value("${webhook.kafka.events-partitions}") int partitions) {
        return TopicBuilder.name(topic).partitions(partitions).build();
    }

    /** Retry tiers in order: the retry after failed attempt 1, 2, 3. */
    @Bean
    public List<RetryTiers.Tier> retryTiers(
            @Value("${webhook.kafka.topics.retry-1m}") String topic1m,
            @Value("${webhook.retry.delay-1m-ms}") long delay1mMs,
            @Value("${webhook.kafka.topics.retry-5m}") String topic5m,
            @Value("${webhook.retry.delay-5m-ms}") long delay5mMs,
            @Value("${webhook.kafka.topics.retry-30m}") String topic30m,
            @Value("${webhook.retry.delay-30m-ms}") long delay30mMs) {
        return List.of(
                new RetryTiers.Tier(topic1m, Duration.ofMillis(delay1mMs)),
                new RetryTiers.Tier(topic5m, Duration.ofMillis(delay5mMs)),
                new RetryTiers.Tier(topic30m, Duration.ofMillis(delay30mMs)));
    }
}
