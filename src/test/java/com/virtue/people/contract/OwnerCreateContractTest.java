package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.security.InternalTenantFilter;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/** C31 (010): C21's five cases, then the owner step's own behaviour. */
class OwnerCreateContractTest extends IntegrationTestBase {

    private static final String SCOPE = "people:owner-create";

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper json = new ObjectMapper();

    private static String body(String email, String doc) {
        return "{\"documentType\":\"CC\",\"documentNumber\":\"" + doc + "\",\"firstName\":\"Ana\","
                + "\"lastName\":\"Ruiz\",\"email\":\"" + email + "\",\"phone\":null,\"positionName\":\"Administrador\"}";
    }

    private MvcResult call(UUID path, UUID header, String token, String content) throws Exception {
        var request = post("/internal/v1/tenants/" + path + "/owner")
                .contentType(MediaType.APPLICATION_JSON).content(content);
        if (header != null) {
            request.header(InternalTenantFilter.TENANT_HEADER, header.toString());
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return mockMvc.perform(request).andReturn();
    }

    @Test
    @DisplayName("no token, a staff session, another audience or an expired token is 401; a missing scope is 403")
    void tokenCases() throws Exception {
        UUID t = UUID.randomUUID();
        String b = body("a-" + UUID.randomUUID() + "@x.test", "D" + UUID.randomUUID());
        assertThat(call(t, t, null, b).getResponse().getStatus()).isEqualTo(401);
        assertThat(call(t, t, TestTokens.forStaff(t, UUID.randomUUID()), b).getResponse().getStatus()).isEqualTo(401);
        assertThat(call(t, t, TestTokens.forService("auth", 300, SCOPE), b).getResponse().getStatus()).isEqualTo(401);
        assertThat(call(t, t, TestTokens.forService("people", -120, SCOPE), b).getResponse().getStatus()).isEqualTo(401);
        assertThat(call(t, t, TestTokens.forService("people", 300, "people:staff-active"), b).getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    @DisplayName("creates the owner once; the same document again returns the same body; another gym never sees them")
    void createsIdempotently() throws Exception {
        UUID t = UUID.randomUUID();
        String token = TestTokens.forService("people", 300, SCOPE);
        String b = body("own-" + UUID.randomUUID() + "@x.test", "D" + UUID.randomUUID());

        MvcResult first = call(t, t, token, b);
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        MvcResult again = call(t, t, token, b);
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(again.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        String staffId = json.readTree(first.getResponse().getContentAsString()).get("staffId").asString();

        UUID other = UUID.randomUUID();
        MvcResult elsewhere = call(other, other, token, b);
        assertThat(elsewhere.getResponse().getStatus()).as("a different gym gets its own person").isEqualTo(201);
        assertThat(elsewhere.getResponse().getContentAsString()).doesNotContain(staffId);
    }

    @Test
    @DisplayName("a header naming another gym than the path is a miss, and no header is a 400")
    void tenantMustMatch() throws Exception {
        UUID t = UUID.randomUUID();
        String token = TestTokens.forService("people", 300, SCOPE);
        String b = body("mm-" + UUID.randomUUID() + "@x.test", "D" + UUID.randomUUID());
        assertThat(call(t, UUID.randomUUID(), token, b).getResponse().getStatus()).isEqualTo(404);
        assertThat(call(t, null, token, b).getResponse().getStatus()).isEqualTo(400);
    }
}
