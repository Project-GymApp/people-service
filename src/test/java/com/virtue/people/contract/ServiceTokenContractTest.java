package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.virtue.people.security.InternalTenantFilter;
import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class ServiceTokenContractTest extends IntegrationTestBase {

    private static final UUID TENANT = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    record Contract(String name, String scope, String otherScope) {

        MockHttpServletRequestBuilder request() {
            MockHttpServletRequestBuilder request = switch (name) {
                case "C1" -> post("/internal/v1/people/resolve-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tenantId\":\"" + TENANT + "\",\"email\":\"x@y.com\"}");
                case "C4" -> get("/internal/v1/staff/{id}/active", UUID.randomUUID());
                case "C2" -> get("/internal/v1/clients/{id}/summary", UUID.randomUUID());
                case "C35" -> get("/internal/v1/clients/{id}/email", UUID.randomUUID());
                case "C36" -> put("/internal/v1/clients/{id}/email", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"new@example.com\"}");
                case "C39" -> post("/internal/v1/registrations/resolve")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"link\":\"x\"}");
                case "C40" -> post("/internal/v1/registrations/confirm")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"link\":\"x\"}");
                case "C3" -> post("/internal/v1/people/summaries")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientIds\":[]}");
                case "C22" -> get("/internal/v1/clients");
                case "C22 counts" -> get("/internal/v1/clients/counts");
                default -> throw new IllegalArgumentException(name);
            };
            return request.header(InternalTenantFilter.TENANT_HEADER, TENANT.toString());
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<Contract> contracts() {
        return Stream.of(
                new Contract("C1", "people:resolve-login", "people:staff-active"),
                new Contract("C4", "people:staff-active", "people:resolve-login"),
                new Contract("C2", "people:person-summary", "people:staff-active"),
                new Contract("C35", "people:client-email-read", "people:person-summary"),
                new Contract("C36", "people:client-email-set", "people:client-email-read"),
                new Contract("C39", "people:registration-confirm", "people:client-email-set"),
                new Contract("C40", "people:registration-confirm", "people:client-email-set"),
                new Contract("C3", "people:person-summaries", "people:person-summary"),
                new Contract("C22", "people:clients-list", "people:person-summaries"),
                new Contract("C22 counts", "people:clients-list", "people:person-summaries"));
    }

    private int status(MockHttpServletRequestBuilder request, String token) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return mockMvc.perform(request).andReturn().getResponse().getStatus();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("contracts")
    @DisplayName("no token, a staff session, another audience's token or an expired one is 401")
    void unauthenticated(Contract contract) throws Exception {
        assertThat(status(contract.request(), null)).as("no token").isEqualTo(401);
        assertThat(status(contract.request(), TestTokens.forStaff(TENANT, UUID.randomUUID())))
                .as("staff session").isEqualTo(401);
        assertThat(status(contract.request(),
                TestTokens.forService("organization", 300, contract.scope())))
                .as("token for another service").isEqualTo(401);
        assertThat(status(contract.request(),
                TestTokens.forService("people", -120, contract.scope())))
                .as("expired token").isEqualTo(401);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("contracts")
    @DisplayName("a token without the contract's scope is 403; with it, the contract answers")
    void scoped(Contract contract) throws Exception {
        assertThat(status(contract.request(),
                TestTokens.forService("people", 300, contract.otherScope())))
                .as("missing scope").isEqualTo(403);
        assertThat(status(contract.request(),
                TestTokens.forService("people", 300, contract.scope())))
                .as("right token").isNotIn(401, 403);
    }

    @Test
    @DisplayName("C35 answers Scheduling, its second caller, on the scope Auth grants it; its other scopes do not open it")
    void clientEmailForScheduling() throws Exception {
        MockHttpServletRequestBuilder granted = get("/internal/v1/clients/{id}/email", UUID.randomUUID())
                .header(InternalTenantFilter.TENANT_HEADER, TENANT.toString());
        assertThat(status(granted, TestTokens.forCaller("scheduling", "people", 300, "people:client-email-read")))
                .isNotIn(401, 403);
        MockHttpServletRequestBuilder others = get("/internal/v1/clients/{id}/email", UUID.randomUUID())
                .header(InternalTenantFilter.TENANT_HEADER, TENANT.toString());
        assertThat(status(others, TestTokens.forCaller("scheduling", "people", 300,
                "people:person-summary", "people:person-summaries", "people:staff-active"))).isEqualTo(403);
    }

    @Test
    @DisplayName("a service token is not a staff session")
    void serviceTokenIsNotASession() throws Exception {
        assertThat(status(get("/api/v1/clients"),
                TestTokens.forService("people", 300, TestTokens.ALL_SCOPES))).isEqualTo(401);
    }
}
