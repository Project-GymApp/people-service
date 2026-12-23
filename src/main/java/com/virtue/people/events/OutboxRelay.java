package com.virtue.people.events;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "virtue.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    static final String EXCHANGE = "virtue.people";
    static final String NOTIFICATION_EXCHANGE = "notification";
    static final String SEND_ROUTING_KEY = "message.send";

    private final OutboxRepository repository;
    private final RabbitTemplate rabbitTemplate;
    private final DeliveryCipher cipher;
    private final int batchSize;
    private final int maxAttempts;

    public OutboxRelay(OutboxRepository repository, RabbitTemplate rabbitTemplate,
            DeliveryCipher cipher,
            @Value("${virtue.outbox.relay.batch-size:100}") int batchSize,
            @Value("${virtue.outbox.relay.max-attempts:10}") int maxAttempts) {
        this.repository = repository;
        this.rabbitTemplate = rabbitTemplate;
        this.cipher = cipher;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
    }

    @Scheduled(fixedDelayString = "${virtue.outbox.relay.poll-interval:5s}")
    @Transactional
    public void drain() {
        repository.emptyExpired(Instant.now());
        List<OutboxRecord> pending = repository.pending(maxAttempts, Instant.now(), Limit.of(batchSize));
        for (OutboxRecord record : pending) {
            try {
                publish(record);
                record.markPublished(Instant.now());
            } catch (RuntimeException e) {
                record.recordAttempt();
                log.warn("Could not publish outbox event {} ({}), attempt {}",
                        record.getId(), record.getEventType(), record.getAttempts(), e);
            }
        }
    }

    private void publish(OutboxRecord record) {
        if (record.getKind() == OutboxRecord.Kind.EVENT) {
            rabbitTemplate.convertAndSend(EXCHANGE, record.getEventType(), record.getPayload());
            return;
        }
        long life = Duration.between(Instant.now(), record.getExpiresAt()).toMillis();
        if (life <= 0) {
            throw new IllegalStateException("The message expired before it was sent");
        }
        rabbitTemplate.send(NOTIFICATION_EXCHANGE, SEND_ROUTING_KEY, MessageBuilder
                .withBody(cipher.open(record.sealed(), record.getId()))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setMessageId(record.getId().toString())
                .setExpiration(String.valueOf(life))
                .build());
    }
}
