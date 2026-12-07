package com.webhookdelivery.service;

import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.kafka.message.EventMessage;
import com.webhookdelivery.kafka.message.RetryMessage;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

@Service
public class RetryService {

    private final JsonMapper jsonMapper;
    private final WebhookConfigService webhookConfigService;
    private final DeliveryService deliveryService;

    public RetryService(JsonMapper jsonMapper,
                        WebhookConfigService webhookConfigService,
                        DeliveryService deliveryService) {
        this.jsonMapper = jsonMapper;
        this.webhookConfigService = webhookConfigService;
        this.deliveryService = deliveryService;
    }

    /** Performs a due retry. The webhook config is re-read (not taken from the message) so URL/secret/active are current. */
    public void retry(RetryMessage retry) {
        EventMessage event = jsonMapper.readValue(retry.event(), EventMessage.class);
        Optional<WebhookResponse> webhook = webhookConfigService.findActiveById(retry.webhookConfigId());
        if (webhook.isPresent()) {
            deliveryService.deliver(event, retry.event(), webhook.get(), retry.attemptNumber());
        } else {
            deliveryService.abandon(event, retry.webhookConfigId(), retry.attemptNumber(),
                    "Webhook config is inactive or no longer exists");
        }
        deliveryService.refreshEventStatus(event.eventId());
    }
}
