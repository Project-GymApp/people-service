package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.virtue.people.events.EnrollmentCompletedConsumer;
import com.virtue.people.security.TenantContext;
import com.virtue.people.support.FakeOrganization;
import com.virtue.people.support.FakeOrganization.Gym;
import com.virtue.people.support.RegistrationTestBase;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.beans.factory.annotation.Autowired;

class AwaitingEnrollmentTest extends RegistrationTestBase {

    private final Gym gym = FakeOrganization.gym();

    @Autowired
    private EnrollmentCompletedConsumer consumer;

    private String register() throws Exception {
        String email = newEmail();
        send(gym, laura(email));
        return (String) read(confirm(gym.tenantId(), linkSentTo(email))).get("clientId");
    }

    private Map<String, Object> list(String query) throws Exception {
        return read(asStaff(gym, get("/api/v1/clients/awaiting-enrollment" + query), "clients.read"));
    }

    @SuppressWarnings("unchecked")
    private static List<Object> clientIds(Map<String, Object> page) {
        return ((List<Map<String, Object>>) page.get("items")).stream().map(i -> i.get("clientId")).toList();
    }

    private void enrolled(UUID tenantId, String clientId, String at) {
        consumer.receive(new Message("""
                {"eventId":"%s","eventType":"billing.enrollment.completed","eventVersion":1,"tenantId":"%s",
                 "occurredAt":"%s","actorType":"CLIENT","actorStaffId":null,
                 "payload":{"enrollmentId":"%s","clientId":"%s","branchId":null,"membershipId":"%s"}}
                """.formatted(UUID.randomUUID(), tenantId, at, UUID.randomUUID(), clientId, UUID.randomUUID())
                .getBytes(StandardCharsets.UTF_8)));
        assertThat(TenantContext.current()).isEmpty();
    }

    @Test
    @DisplayName("those who registered themselves and were never enrolled, latest first, with how many and by pages")
    void latestFirst() throws Exception {
        registerAtTheDesk(gym, newEmail(), null);
        List<Object> registered = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            registered.addFirst(register());
        }
        Map<String, Object> page = list("?limit=2");
        assertThat(page).containsEntry("total", 5);
        List<Object> seen = new ArrayList<>(clientIds(page));
        while (page.get("nextCursor") != null) {
            page = list("?limit=2&cursor=" + page.get("nextCursor"));
            seen.addAll(clientIds(page));
        }
        assertThat(seen).isEqualTo(registered);
        assertThat(((List<?>) list("?limit=1").get("items")).getFirst())
                .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsOnlyKeys("clientId", "displayName", "email", "phone", "registeredAt", "documentChecked", "documentMatch")
                .containsEntry("displayName", "Laura Gómez").containsEntry("documentChecked", false);
    }

    @Test
    @DisplayName("they leave when enrolled, however often and in whatever order it is told, or when deactivated")
    void leaving() throws Exception {
        String first = register();
        String second = register();
        enrolled(gym.tenantId(), first, "2026-12-22T15:00:00Z");
        enrolled(gym.tenantId(), first, "2026-12-22T15:00:00Z");
        enrolled(gym.tenantId(), first, "2026-12-20T15:00:00Z");
        enrolled(gym.tenantId(), first, "2026-12-29T15:00:00Z");
        assertThat(count("SELECT count(*) FROM clients WHERE id = ? AND enrolled_at = '2026-12-20T15:00:00Z'",
                UUID.fromString(first))).isEqualTo(1);
        assertThat(clientIds(list(""))).containsExactly(second);
        run("UPDATE clients SET status = 'INACTIVE' WHERE id = ?", UUID.fromString(second));
        assertThat(list("")).containsEntry("total", 0).containsEntry("items", List.of()).containsEntry("nextCursor", null);
    }

    @Test
    @DisplayName("an event of another gym changes nobody, and one that cannot be read goes to the dead letters")
    void strangeEvents() throws Exception {
        String clientId = register();
        enrolled(UUID.randomUUID(), clientId, "2026-12-22T15:00:00Z");
        assertThat(list("")).containsEntry("total", 1);
        for (String body : List.of("", "not json", "{}", "{\"tenantId\":\"x\"}")) {
            assertThatThrownBy(() -> consumer.receive(new Message(body.getBytes(StandardCharsets.UTF_8))))
                    .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        }
    }

    @Test
    @DisplayName("only staff who may read clients, and only of their gym")
    void onlyWhoReadsClients() throws Exception {
        register();
        assertThat(asStaff(gym, get("/api/v1/clients/awaiting-enrollment"), "clients.update").getStatus()).isEqualTo(403);
        assertThat(read(asStaff(FakeOrganization.gym(), get("/api/v1/clients/awaiting-enrollment"), "clients.read")))
                .containsEntry("total", 0);
    }
}
