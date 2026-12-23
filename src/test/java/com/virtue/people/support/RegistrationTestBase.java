package com.virtue.people.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.security.InternalTenantFilter;
import com.virtue.people.support.FakeOrganization.Gym;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

public abstract class RegistrationTestBase extends IntegrationTestBase {

    protected static final String VERSION = "2026-12";

    protected final ObjectMapper json = new ObjectMapper();

    @Autowired
    protected MockMvc mockMvc;

    @Value("${virtue.outbox.key}")
    private String outboxKey;

    protected static String newEmail() {
        return "person-" + UUID.randomUUID() + "@example.com";
    }

    protected static String newDocument() {
        return String.valueOf(ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L));
    }

    protected static String newSource() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return "203.%d.%d.%d".formatted(random.nextInt(256), random.nextInt(256), random.nextInt(1, 255));
    }

    protected static Map<String, Object> laura(String email) {
        Map<String, Object> body = new HashMap<>();
        body.put("firstName", "Laura");
        body.put("lastName", "Gómez");
        body.put("documentType", "CC");
        body.put("documentNumber", newDocument());
        body.put("birthDate", "1995-04-12");
        body.put("email", email);
        body.put("phone", "+57 300 123 4567");
        body.put("privacyVersion", VERSION);
        body.put("privacyAccepted", true);
        return body;
    }

    protected static Map<String, Object> with(Map<String, Object> body, String field, Object value) {
        Map<String, Object> changed = new HashMap<>(body);
        changed.put(field, value);
        return changed;
    }

    protected MockHttpServletResponse send(Gym gym, Map<String, Object> body) throws Exception {
        return send(gym, body, newSource());
    }

    protected MockHttpServletResponse send(Gym gym, Map<String, Object> body, String source) throws Exception {
        return ask(post("/public/v1/gyms/{slug}/registrations", gym.slug()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)), source);
    }

    protected MockHttpServletResponse form(Gym gym) throws Exception {
        return ask(get("/public/v1/gyms/{slug}/registration", gym.slug()), newSource());
    }

    protected MockHttpServletResponse correct(String correction, String email) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("correction", correction);
        body.put("email", email);
        return ask(post("/public/v1/registrations/correction").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)), newSource());
    }

    protected MockHttpServletResponse ask(MockHttpServletRequestBuilder request, String source) throws Exception {
        return mockMvc.perform(request.with(r -> {
            r.setRemoteAddr(source);
            return r;
        })).andReturn().getResponse();
    }

    protected MockHttpServletResponse resolve(UUID tenantId, String link) throws Exception {
        return internal("resolve", tenantId, link);
    }

    protected MockHttpServletResponse confirm(UUID tenantId, String link) throws Exception {
        return internal("confirm", tenantId, link);
    }

    private MockHttpServletResponse internal(String act, UUID tenantId, String link) throws Exception {
        return mockMvc.perform(post("/internal/v1/registrations/" + act)
                        .header("Authorization", "Bearer " + TestTokens.forService("people", 300, "people:registration-confirm"))
                        .header(InternalTenantFilter.TENANT_HEADER, tenantId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("link", link))))
                .andReturn().getResponse();
    }

    protected MockHttpServletResponse asStaff(Gym gym, MockHttpServletRequestBuilder request, String... permissions)
            throws Exception {
        return mockMvc.perform(request.header("Authorization",
                "Bearer " + TestTokens.forStaff(gym.tenantId(), UUID.randomUUID(), permissions))).andReturn().getResponse();
    }

    protected UUID registerAtTheDesk(Gym gym, String email, String document) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("firstName", "Marta", "lastName", "Ríos", "email", email));
        if (document != null) {
            body.put("documentType", "CC");
            body.put("documentNumber", document);
        }
        MockHttpServletResponse response = asStaff(gym, post("/api/v1/clients").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)), "clients.create");
        assertThat(response.getStatus()).isEqualTo(201);
        return UUID.fromString((String) read(response).get("clientId"));
    }

    protected Map<String, Object> client(Gym gym, String clientId) throws Exception {
        MockHttpServletResponse response = asStaff(gym, get("/api/v1/clients/{id}", clientId), "clients.read");
        assertThat(response.getStatus()).isEqualTo(200);
        return read(response);
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> read(MockHttpServletResponse response) throws Exception {
        return json.readValue(response.getContentAsString(StandardCharsets.UTF_8), Map.class);
    }

    protected String linkSentTo(String email) throws Exception {
        List<Map<String, Object>> messages = messagesTo(email);
        assertThat(messages).as("messages to " + email).isNotEmpty();
        return (String) messages.getLast().get("capability");
    }

    @SuppressWarnings("unchecked")
    protected List<Map<String, Object>> messagesTo(String email) throws Exception {
        List<Map<String, Object>> found = new ArrayList<>();
        SecretKeySpec key = new SecretKeySpec(Base64.getDecoder().decode(outboxKey), "AES");
        try (Connection connection = ownerConnection();
                PreparedStatement s = connection.prepareStatement("SELECT id, payload_encrypted, iv, auth_tag "
                        + "FROM outbox WHERE kind = 'DELIVERY' AND payload_encrypted IS NOT NULL ORDER BY occurred_at");
                ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, rs.getBytes(3)));
                cipher.updateAAD(rs.getString(1).getBytes(StandardCharsets.UTF_8));
                ByteArrayOutputStream sealed = new ByteArrayOutputStream();
                sealed.writeBytes(rs.getBytes(2));
                sealed.writeBytes(rs.getBytes(4));
                Map<String, Object> envelope = json.readValue(cipher.doFinal(sealed.toByteArray()), Map.class);
                Map<String, Object> payload = (Map<String, Object>) envelope.get("payload");
                if (email.equalsIgnoreCase((String) payload.get("to"))) {
                    found.add(payload);
                }
            }
        }
        return found;
    }

    protected static String text(String sql, Object... values) throws SQLException {
        try (Connection connection = ownerConnection(); PreparedStatement s = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                s.setObject(i + 1, values[i]);
            }
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    protected static void run(String sql, Object... values) throws SQLException {
        try (Connection connection = ownerConnection(); PreparedStatement s = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                s.setObject(i + 1, values[i]);
            }
            s.executeUpdate();
        }
    }

    protected static int count(String sql, Object... values) throws SQLException {
        try (Connection connection = ownerConnection(); PreparedStatement s = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                s.setObject(i + 1, values[i]);
            }
            try (ResultSet rs = s.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    protected static int clientsOf(Gym gym) throws SQLException {
        return count("SELECT count(*) FROM clients WHERE tenant_id = ?", gym.tenantId());
    }
}
