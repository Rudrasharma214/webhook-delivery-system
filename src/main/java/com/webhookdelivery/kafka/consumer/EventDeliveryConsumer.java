package com.webhookdelivery.kafka.consumer;

import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.kafka.message.EventMessage;
import com.webhookdelivery.service.DeliveryService;
import com.webhookdelivery.service.WebhookConfigService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class EventDeliveryConsumer {

    private final JsonMapper jsonMapper;
    private final WebhookConfigService webhookConfigService;
    private final DeliveryService deliveryService;

    public EventDeliveryConsumer(JsonMapper jsonMapper,
                                 WebhookConfigService webhookConfigService,
                                 DeliveryService deliveryService) {
        this.jsonMapper = jsonMapper;
        this.webhookConfigService = webhookConfigService;
        this.deliveryService = deliveryService;
    }

    /** The offset is committed only after every matching webhook has been attempted, logged and the event status refreshed. */
    @KafkaListener(topics = "${webhook.kafka.topics.events}")
    public void onEvent(String message, Acknowledgment acknowledgment) {
        EventMessage event = jsonMapper.readValue(message, EventMessage.class);
        for (WebhookResponse webhook : webhookConfigService.findActive(event.tenantId(), event.eventType())) {
            deliveryService.deliver(event, message, webhook, DeliveryService.FIRST_ATTEMPT);
        }
        deliveryService.refreshEventStatus(event.eventId());
        acknowledgment.acknowledge();
    }
}
