package com.webhookdelivery.service;

import com.webhookdelivery.db.dto.response.WebhookResponse;
import com.webhookdelivery.kafka.message.EventMessage;
import com.webhookdelivery.kafka.message.RetryMessage;
import java.util.Optional;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
public class RetryService {

    private final JsonMapper jsonMapper;
    private final WebhookConfigService webhookConfigService;
    private final DeliveryService deliveryService;

    public RetryService(
            JsonMapper jsonMapper, WebhookConfigService webhookConfigService, DeliveryService deliveryService) {
        this.jsonMapper = jsonMapper;
        this.webhookConfigService = webhookConfigService;
        this.deliveryService = deliveryService;
    }

    /** Performs a due retry, re-reading the webhook so its URL, secret and active flag are current. */
    public void retry(RetryMessage retry) {
        EventMessage event = jsonMapper.readValue(retry.event(), EventMessage.class);
        Optional<WebhookResponse> webhook = webhookConfigService.findActiveById(retry.webhookConfigId());
        if (webhook.isPresent()) {
            deliveryService.deliver(event, retry.event(), webhook.get(), retry.attemptNumber());
        } else {
            deliveryService.abandon(
                    event,
                    retry.webhookConfigId(),
                    retry.attemptNumber(),
                    "Webhook config is inactive or no longer exists");
        }
        deliveryService.refreshEventStatus(event.eventId());
    }
}
