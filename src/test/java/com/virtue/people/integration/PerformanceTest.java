package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/**
 * SC-005: a receptionist finds an existing member among ten thousand in under
 * three seconds.
 *
 * <p>The gym is seeded directly in the database rather than through ten thousand
 * HTTP requests — what is under test is the query and its indexes, not the
 * registration endpoint, which has its own tests.
 *
 * <p>Three seconds is a generous budget for an indexed prefix scan; the point of
 * the assertion is not the number but the shape. If this ever approaches it,
 * something has stopped using an index and the whole front desk will feel it.
 */
class PerformanceTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();
    private static final int MEMBERS = 10_000;
    private static final String NEEDLE_LAST_NAME = "Zuluagaperformance";

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @BeforeAll
    static void seedATenThousandMemberGym() throws Exception {
        try (Connection owner = ownerConnection()) {
            owner.setAutoCommit(false);
            try (PreparedStatement person = owner.prepareStatement(
                            "INSERT INTO users (id, tenant_id, document_type, document_number, "
                                    + "first_name, last_name, email, status, created_at, updated_at) "
                                    + "VALUES (?, ?, 'CC', ?, ?, ?, ?, 'ACTIVE', now(), now())");
                    PreparedStatement client = owner.prepareStatement(
                            "INSERT INTO clients (id, tenant_id, user_id, registration_date, "
                                    + "status, created_at, updated_at) "
                                    + "VALUES (?, ?, ?, ?, 'ACTIVE', now(), now())")) {

                for (int i = 0; i < MEMBERS; i++) {
                    UUID userId = UUID.randomUUID();
                    // One needle among ten thousand; everyone else shares a
                    // surname prefix, so the index cannot get lucky.
                    String lastName = i == MEMBERS / 2 ? NEEDLE_LAST_NAME : "Perezmasivo";

                    person.setObject(1, userId);
                    person.setObject(2, TENANT);
                    person.setString(3, "PERF-" + i + "-" + UUID.randomUUID());
                    person.setString(4, "Miembro" + i);
                    person.setString(5, lastName);
                    person.setString(6, "perf-" + i + "-" + UUID.randomUUID() + "@example.com");
                    person.addBatch();

                    client.setObject(1, UUID.randomUUID());
                    client.setObject(2, TENANT);
                    client.setObject(3, userId);
                    client.setObject(4, LocalDate.now());
                    client.addBatch();

                    if (i % 1000 == 0) {
                        person.executeBatch();
                        client.executeBatch();
                    }
                }
                person.executeBatch();
                client.executeBatch();
                owner.commit();
            }
        }
    }

    @Test
    @DisplayName("one member is found among ten thousand in under three seconds")
    void findsOneAmongTenThousand() throws Exception {
        Instant started = Instant.now();
        MvcResult result = mockMvc.perform(get("/api/v1/clients?q=" + NEEDLE_LAST_NAME)
                        .header("Authorization", bearer("clients.read")))
                .andReturn();
        Duration took = Duration.between(started, Instant.now());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(items(result)).hasSize(1);
        assertThat(took).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    @DisplayName("a page of a ten thousand member gym comes back promptly")
    void pagesQuickly() throws Exception {
        Instant started = Instant.now();
        MvcResult result = mockMvc.perform(get("/api/v1/clients?limit=50")
                        .header("Authorization", bearer("clients.read")))
                .andReturn();
        Duration took = Duration.between(started, Instant.now());

        assertThat(items(result)).hasSize(50);
        assertThat(took).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    @DisplayName("filtering by branch stays quick, which is what the closure screen needs")
    void branchFilterIsIndexed() throws Exception {
        Instant started = Instant.now();
        MvcResult result = mockMvc.perform(
                        get("/api/v1/clients?branchId=" + UUID.randomUUID())
                                .header("Authorization", bearer("clients.read")))
                .andReturn();
        Duration took = Duration.between(started, Instant.now());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(took).isLessThan(Duration.ofSeconds(3));
    }

    private List<?> items(MvcResult result) throws Exception {
        Map<String, Object> page =
                json.readValue(result.getResponse().getContentAsString(), Map.class);
        return (List<?>) page.get("items");
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(TENANT, UUID.randomUUID(), permissions);
    }
}
