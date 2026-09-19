package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.ObjectMapper;

/**
 * Checks the running service against the published contract rather than against
 * anyone's memory of it, so the two cannot drift apart silently (spec FR-096).
 */
class OperatorContractTest extends IntegrationTestBase {

    private static final String BASE = "http://localhost:" + OPERATOR_PORT + "/operator/v1/tenants";

    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    @Test
    @DisplayName("the response carries exactly the fields the contract declares")
    void responseMatchesTheDeclaredSchema() throws Exception {
        HttpResponse<String> response = provisionOwner(UUID.randomUUID(), newEmail());

        assertThat(response.statusCode()).isEqualTo(201);
        Map<String, Object> body = json.readValue(response.body(), Map.class);
        assertThat(body.keySet()).isEqualTo(declaredProperties("OwnerResponse"));
    }

    @Test
    @DisplayName("a retry answers 200 with the same body, as the contract says")
    void retryAnswersTwoHundred() throws Exception {
        UUID tenantId = UUID.randomUUID();
        String email = newEmail();

        HttpResponse<String> first = provisionOwner(tenantId, email);
        HttpResponse<String> second = provisionOwner(tenantId, email);

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(second.body()).isEqualTo(first.body());
    }

    @Test
    @DisplayName("a request without the operator credential is refused")
    void credentialIsRequired() throws Exception {
        HttpResponse<String> response = send(HttpRequest
                .newBuilder(URI.create(BASE + "/" + UUID.randomUUID() + "/owner"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(ownerBody(newEmail()))));

        assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("a staff session token is refused whatever permissions it carries")
    void staffTokenIsRefusedOnTheOperatorPort() throws Exception {
        String token = TestTokens.forStaff(UUID.randomUUID(), UUID.randomUUID(),
                "staff.create", "users.update", "clients.create");

        HttpResponse<String> response = send(HttpRequest
                .newBuilder(URI.create(BASE + "/" + UUID.randomUUID() + "/owner"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(ownerBody(newEmail()))));

        // The operator surface is not a more-privileged version of the staff
        // API: it is a different door, and a staff token is not a key to it.
        assertThat(response.statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("a request missing a required field is refused")
    void requiredFieldsAreEnforced() throws Exception {
        HttpResponse<String> response = send(HttpRequest
                .newBuilder(URI.create(BASE + "/" + UUID.randomUUID() + "/owner"))
                .header("Content-Type", "application/json")
                .header("X-Operator-Credential", OPERATOR_CREDENTIAL)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"firstName\":\"Ana\",\"lastName\":\"Ruiz\"}")));

        assertThat(response.statusCode()).isEqualTo(400);
    }

    private HttpResponse<String> provisionOwner(UUID tenantId, String email) throws Exception {
        return send(HttpRequest.newBuilder(URI.create(BASE + "/" + tenantId + "/owner"))
                .header("Content-Type", "application/json")
                .header("X-Operator-Credential", OPERATOR_CREDENTIAL)
                .POST(HttpRequest.BodyPublishers.ofString(ownerBody(email))));
    }

    private String ownerBody(String email) {
        return """
                {"documentType":"CC","documentNumber":"%s","firstName":"Ana","lastName":"Ruiz",
                 "email":"%s","phone":"+57 300 000 0000","positionName":"Administrador"}
                """.formatted("DOC-" + UUID.randomUUID(), email);
    }

    private String newEmail() {
        return "contract-" + UUID.randomUUID() + "@northgym.com";
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @SuppressWarnings("unchecked")
    private Set<String> declaredProperties(String schemaName) {
        Map<String, Object> components = (Map<String, Object>) contract().get("components");
        Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");
        Map<String, Object> schema = (Map<String, Object>) schemas.get(schemaName);
        return ((Map<String, Object>) schema.get("properties")).keySet();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> contract() {
        try (InputStream yaml = getClass().getResourceAsStream("/openapi/operator-v1.yaml")) {
            return (Map<String, Object>) new Yaml().load(yaml);
        } catch (Exception e) {
            throw new IllegalStateException("The operator contract is missing from the build", e);
        }
    }
}
