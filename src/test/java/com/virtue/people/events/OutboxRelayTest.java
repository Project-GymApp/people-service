package com.virtue.people.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class OutboxRelayTest extends RegistrationTestBase {

    private final Gym gym = FakeOrganization.gym();
    private final String email = newEmail();
    private final RabbitTemplate broker = mock(RabbitTemplate.class);

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private DeliveryCipher cipher;

    @Autowired
    private TransactionTemplate transactions;

    private void drained(Consumer<OutboxRecord> check) {
        transactions.executeWithoutResult(status -> {
            new OutboxRelay(outbox, broker, cipher, 100_000, 10).drain();
            check.accept(outbox.findAll().stream().filter(r -> r.getKind() == OutboxRecord.Kind.DELIVERY)
                    .filter(r -> gym.tenantId().equals(r.getTenantId())).findFirst().orElseThrow());
            status.setRollbackOnly();
        });
    }

    @Test
    @DisplayName("the message goes to Notification with what is left of its life, and nothing of it stays")
    @SuppressWarnings("unchecked")
    void sendsAndForgets() throws Exception {
        send(gym, laura(email));
        Map<String, Object> payload = messagesTo(email).getFirst();
        drained(record -> {
            assertThat(record.getPublishedAt()).isNotNull();
            assertThat(record.sealed()).isEqualTo(new DeliveryCipher.Sealed(null, null, null));
            ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
            verify(broker, atLeastOnce()).send(eq("notification"), eq("message.send"), sent.capture());
            Message message = sent.getAllValues().stream()
                    .filter(m -> record.getId().toString().equals(m.getMessageProperties().getMessageId())).findFirst().orElseThrow();
            Map<String, Object> envelope = json.readValue(message.getBody(), Map.class);
            assertThat(envelope).containsEntry("eventId", record.getId().toString()).containsEntry("payload", payload)
                    .containsEntry("eventType", "notification.message.send").containsEntry("eventVersion", 1)
                    .containsEntry("tenantId", gym.tenantId().toString()).containsEntry("actorType", "SYSTEM");
            assertThat(message.getMessageProperties().getContentType()).isEqualTo("application/json");
            assertThat(message.getMessageProperties().getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
            assertThat(Long.parseLong(message.getMessageProperties().getExpiration())).isBetween(86_300_000L, 86_400_000L);
        });
    }

    @Test
    @DisplayName("while the broker is down it waits, past any number of attempts, until it expires")
    void waitsUntilItExpires() throws Exception {
        send(gym, laura(email));
        run("UPDATE outbox SET attempts = 500 WHERE tenant_id = ?", gym.tenantId());
        doThrow(new AmqpConnectException(new IllegalStateException("down"))).when(broker)
                .send(anyString(), anyString(), any(Message.class));
        drained(record -> {
            assertThat(record.getAttempts()).isEqualTo(501);
            assertThat(record.getPublishedAt()).isNull();
            assertThat(record.sealed().ciphertext()).isNotEmpty();
        });
    }

    @Test
    @DisplayName("one that expired is never sent and its content goes")
    void neverSendsAnExpiredOne() throws Exception {
        send(gym, laura(email));
        run("UPDATE outbox SET expires_at = now() WHERE tenant_id = ?", gym.tenantId());
        drained(record -> {
            assertThat(record.getPublishedAt()).isNull();
            assertThat(record.sealed()).isEqualTo(new DeliveryCipher.Sealed(null, null, null));
        });
    }

    @Test
    @DisplayName("a sealed message only opens for its own row")
    void boundToItsRow() {
        UUID row = UUID.randomUUID();
        DeliveryCipher.Sealed sealed = cipher.seal("Laura", row);
        assertThat(new String(cipher.open(sealed, row))).isEqualTo("Laura");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> cipher.open(sealed, UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }
}
