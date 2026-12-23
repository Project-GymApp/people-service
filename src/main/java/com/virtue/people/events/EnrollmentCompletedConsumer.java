package com.virtue.people.events;

import com.virtue.people.domain.client.OnlineRegistrants;
import com.virtue.people.security.TenantContext;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class EnrollmentCompletedConsumer {

    static final String QUEUE = "people.billing.enrollment-completed";

    private final OnlineRegistrants registrants;
    private final ObjectMapper json;

    public EnrollmentCompletedConsumer(OnlineRegistrants registrants, ObjectMapper json) {
        this.registrants = registrants;
        this.json = json;
    }

    record Enrollment(UUID tenantId, UUID clientId, Instant at) {
    }

    @RabbitListener(queues = QUEUE)
    public void receive(Message message) {
        Enrollment enrollment = read(message.getBody());
        try {
            registrants.enrolled(enrollment.tenantId(), enrollment.clientId(), enrollment.at());
        } finally {
            TenantContext.clear();
        }
    }

    private Enrollment read(byte[] body) {
        try {
            JsonNode envelope = json.readTree(body);
            return new Enrollment(UUID.fromString(envelope.path("tenantId").asString()),
                    UUID.fromString(envelope.path("payload").path("clientId").asString()),
                    Instant.parse(envelope.path("occurredAt").asString()));
        } catch (JacksonException | IllegalArgumentException | DateTimeException e) {
            throw new AmqpRejectAndDontRequeueException("Not an enrollment this service can read");
        }
    }
}
