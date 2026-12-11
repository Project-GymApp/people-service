package com.virtue.people.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.virtue.people.support.IntegrationTestBase;
import com.virtue.people.support.TestTokens;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

/**
 * A gym recording what Virtue does not ship.
 *
 * <p>The type set is fixed so that answers can be checked; the alternative is a
 * label called "data type" and a column of unvalidated free text that every
 * later report has to guess at.
 */
class PersonFieldTest extends IntegrationTestBase {

    /**
     * A gym per test, not per class. Once one test defines a required field,
     * every later registration in that gym correctly refuses without it — so a
     * shared tenant would make these tests depend on each other's leftovers
     * rather than on the behaviour they are checking.
     */
    private final UUID tenant = UUID.randomUUID();

    private final ObjectMapper json = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("an internal name is unique within the gym")
    void nameIsUniquePerGym() throws Exception {
        String name = "blood_type_" + suffix();

        assertThat(defineField(name, "TEXT", null).getResponse().getStatus()).isEqualTo(201);
        assertThat(defineField(name, "TEXT", null).getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    @DisplayName("a value is checked against the type that defines it")
    void valuesAreValidatedByType() throws Exception {
        String number = "locker_" + suffix();
        String date = "joined_" + suffix();
        defineField(number, "NUMBER", null);
        defineField(date, "DATE", null);

        assertThat(registerWith(Map.of(number, "not-a-number")).getResponse().getStatus())
                .isEqualTo(422);
        assertThat(registerWith(Map.of(date, "31/12/2026")).getResponse().getStatus())
                .isEqualTo(422);
        assertThat(registerWith(Map.of(number, "42", date, "2026-12-31"))
                .getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("a choice field accepts only its own choices")
    void choiceFieldsAreClosed() throws Exception {
        String name = "shirt_size_" + suffix();
        defineField(name, "SINGLE_CHOICE", "[\"S\",\"M\",\"L\"]");

        assertThat(registerWith(Map.of(name, "XL")).getResponse().getStatus()).isEqualTo(422);
        assertThat(registerWith(Map.of(name, "M")).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("a choice field without choices is refused outright")
    void choiceFieldNeedsChoices() throws Exception {
        MvcResult result = defineField("empty_choice_" + suffix(), "SINGLE_CHOICE", null);

        // It could never be answered, so it should never exist.
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    @DisplayName("a required field blocks a registration that omits it")
    void requiredFieldsAreEnforcedAtRegistration() throws Exception {
        String name = "emergency_blood_" + suffix();
        defineRequiredField(name);

        MvcResult without = registerWith(Map.of());
        assertThat(without.getResponse().getStatus()).isEqualTo(422);
        assertThat(without.getResponse().getContentAsString()).contains("required");

        assertThat(registerWith(Map.of(name, "O+")).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("a registration refused for a missing required field leaves nothing behind")
    void refusedRegistrationIsNotRecorded() throws Exception {
        String name = "allergies_" + suffix();
        defineRequiredField(name);
        String email = "refused-" + suffix() + "@example.com";

        assertThat(registerWith(email, Map.of()).getResponse().getStatus()).isEqualTo(422);

        // Had the person or the client profile survived the refusal, the
        // corrected attempt would be answered "already registered".
        assertThat(registerWith(email, Map.of(name, "none")).getResponse().getStatus())
                .isEqualTo(201);
    }

    @Test
    @DisplayName("the client's record carries the gym's own fields to clients.read alone (012)")
    void clientRecordCarriesCustomFields() throws Exception {
        String name = "goal_" + suffix();
        defineField(name, "TEXT", null);
        UUID clientId = clientIdOf(userIdOf(registerWith(Map.of(name, "Tone up"))));

        MvcResult read = mockMvc.perform(get("/api/v1/clients/{id}", clientId)
                .header("Authorization", bearer("clients.read"))).andReturn();

        assertThat(read.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> detail = json.readValue(read.getResponse().getContentAsString(), Map.class);
        assertThat(detail.get("customFields")).isEqualTo(Map.of(name, "Tone up"));
    }

    @Test
    @DisplayName("a write naming an older version is refused and changes nothing; the current one goes through (012)")
    void staleIfMatchIsRefused() throws Exception {
        String name = "locker_" + suffix();
        defineField(name, "TEXT", null);
        UUID clientId = clientIdOf(userIdOf(registerWith(Map.of())));
        String read = etagOf(clientId);

        // Someone else answers a field: the version moves even though no column of the client did.
        assertThat(patchClient(clientId, null, "{\"customFields\":{\"" + name + "\":\"12\"}}")
                .getResponse().getStatus()).isEqualTo(200);

        MvcResult stale = patchClient(clientId, read, "{\"phone\":\"+57 300 555 5555\"}");
        assertThat(stale.getResponse().getStatus()).isEqualTo(412);
        assertThat(stale.getResponse().getContentAsString()).contains("precondition-failed");

        String current = etagOf(clientId);
        assertThat(current).isNotEqualTo(read);
        MvcResult fresh = patchClient(clientId, current, "{\"phone\":\"+57 300 555 5555\"}");
        assertThat(fresh.getResponse().getStatus()).isEqualTo(200);
        assertThat(fresh.getResponse().getHeader("ETag")).isEqualTo(etagOf(clientId)).isNotEqualTo(current);

        MvcResult deactivate = mockMvc.perform(post("/api/v1/clients/{id}/deactivate", clientId)
                .header("Authorization", bearer("clients.update")).header("If-Match", current)).andReturn();
        assertThat(deactivate.getResponse().getStatus()).as("the version before the phone change").isEqualTo(412);
    }

    private String etagOf(UUID clientId) throws Exception {
        String etag = mockMvc.perform(get("/api/v1/clients/{id}", clientId)
                .header("Authorization", bearer("clients.read"))).andReturn().getResponse().getHeader("ETag");
        assertThat(etag).isNotBlank();
        return etag;
    }

    private MvcResult patchClient(UUID clientId, String ifMatch, String body) throws Exception {
        var request = patch("/api/v1/clients/{id}", clientId)
                .header("Authorization", bearer("clients.update"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        return mockMvc.perform(ifMatch == null ? request : request.header("If-Match", ifMatch)).andReturn();
    }

    @Test
    @DisplayName("an edit refused for a bad answer changes nothing")
    void refusedEditIsNotRecorded() throws Exception {
        String name = "locker_" + suffix();
        defineField(name, "NUMBER", null);
        UUID userId = userIdOf(registerWith(Map.of()));

        MvcResult refused = mockMvc.perform(patch("/api/v1/clients/{id}", clientIdOf(userId))
                        .header("Authorization", bearer("clients.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"+57 300 444 4444\",\"customFields\":{\"" + name
                                + "\":\"not-a-number\"}}"))
                .andReturn();
        assertThat(refused.getResponse().getStatus()).isEqualTo(422);

        MvcResult read = mockMvc.perform(get("/api/v1/people/{id}", userId)
                .header("Authorization", bearer("users.read"))).andReturn();
        assertThat(read.getResponse().getContentAsString()).doesNotContain("300 444 4444");
    }

    @Test
    @DisplayName("people registered before a field became required stay valid")
    void requirementIsNotRetroactive() throws Exception {
        UUID userId = userIdOf(registerWith(Map.of()));

        String name = "late_requirement_" + suffix();
        UUID fieldId = fieldIdOf(defineField(name, "TEXT", null));
        makeRequired(fieldId);

        // Still readable, and still editable: a gym deciding today that it wants
        // everyone's blood type has not invalidated everyone who joined before
        // it thought to ask.
        MvcResult read = mockMvc.perform(get("/api/v1/people/{id}", userId)
                .header("Authorization", bearer("users.read"))).andReturn();
        assertThat(read.getResponse().getStatus()).isEqualTo(200);

        MvcResult edited = mockMvc.perform(patch("/api/v1/clients/{id}", clientIdOf(userId))
                        .header("Authorization", bearer("clients.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"+57 300 333 3333\"}"))
                .andReturn();
        assertThat(edited.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("a recorded answer replaces rather than accumulates")
    void oneValuePerFieldPerPerson() throws Exception {
        String name = "referral_" + suffix();
        defineField(name, "TEXT", null);
        UUID userId = userIdOf(registerWith(Map.of(name, "Instagram")));

        mockMvc.perform(patch("/api/v1/clients/{id}", clientIdOf(userId))
                .header("Authorization", bearer("clients.update"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"customFields\":{\"" + name + "\":\"A friend\"}}")).andReturn();

        assertThat(customFields(userId)).containsEntry(name, "A friend");
    }

    @Test
    @DisplayName("a non-editable field refuses a change to a recorded answer")
    void nonEditableFieldsAreWriteOnce() throws Exception {
        String name = "first_seen_" + suffix();
        UUID fieldId = fieldIdOf(defineField(name, "TEXT", null));
        UUID userId = userIdOf(registerWith(Map.of(name, "2026-01-01")));

        mockMvc.perform(patch("/api/v1/person-fields/{id}", fieldId)
                .header("Authorization", bearer("user_fields.write"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"editable\":false}")).andReturn();

        MvcResult change = mockMvc.perform(patch("/api/v1/clients/{id}", clientIdOf(userId))
                        .header("Authorization", bearer("clients.update"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customFields\":{\"" + name + "\":\"2026-02-02\"}}"))
                .andReturn();

        assertThat(change.getResponse().getStatus()).isEqualTo(422);
        assertThat(customFields(userId)).containsEntry(name, "2026-01-01");
    }

    @Test
    @DisplayName("deactivating a field keeps every answer already given")
    void answersSurviveTheirField() throws Exception {
        String name = "old_question_" + suffix();
        UUID fieldId = fieldIdOf(defineField(name, "TEXT", null));
        UUID userId = userIdOf(registerWith(Map.of(name, "recorded")));

        mockMvc.perform(post("/api/v1/person-fields/{id}/deactivate", fieldId)
                .header("Authorization", bearer("user_fields.write"))).andReturn();

        // The answers are the gym's data, not the field's.
        assertThat(customFields(userId)).containsEntry(name, "recorded");
    }

    @Test
    @DisplayName("an unknown field name is refused rather than silently dropped")
    void unknownFieldsAreRefused() throws Exception {
        MvcResult result = registerWith(Map.of("no_such_field_" + suffix(), "x"));

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
    }

    private MvcResult defineField(String name, String type, String optionsJson) throws Exception {
        String options = optionsJson == null ? "" : ",\"options\":" + optionsJson;
        return mockMvc.perform(post("/api/v1/person-fields")
                        .header("Authorization", bearer("user_fields.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"label\":\"" + name
                                + "\",\"type\":\"" + type + "\"" + options + "}"))
                .andReturn();
    }

    private void defineRequiredField(String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/person-fields")
                        .header("Authorization", bearer("user_fields.write"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"label\":\"" + name
                                + "\",\"type\":\"TEXT\",\"required\":true}"))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
    }

    private void makeRequired(UUID fieldId) throws Exception {
        mockMvc.perform(patch("/api/v1/person-fields/{id}", fieldId)
                .header("Authorization", bearer("user_fields.write"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"required\":true}")).andReturn();
    }

    private MvcResult registerWith(Map<String, String> customFields) throws Exception {
        return registerWith("field-" + UUID.randomUUID() + "@example.com", customFields);
    }

    private MvcResult registerWith(String email, Map<String, String> customFields) throws Exception {
        String fields = customFields.entrySet().stream()
                .map(entry -> "\"" + entry.getKey() + "\":\"" + entry.getValue() + "\"")
                .collect(java.util.stream.Collectors.joining(","));

        return mockMvc.perform(post("/api/v1/clients")
                        .header("Authorization", bearer("clients.create"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"firstName":"Ana","lastName":"Ruiz","email":"%s",
                                 "customFields":{%s}}
                                """.formatted(email, fields)))
                .andReturn();
    }

    private Map<String, String> customFields(UUID userId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/people/{id}", userId)
                .header("Authorization", bearer("users.read"))).andReturn();
        Map<String, Object> view =
                json.readValue(result.getResponse().getContentAsString(), Map.class);
        return (Map<String, String>) view.get("customFields");
    }

    private UUID userIdOf(MvcResult registration) throws Exception {
        assertThat(registration.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                registration.getResponse().getContentAsString(), Map.class).get("userId"));
    }

    private UUID clientIdOf(UUID userId) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/people/{id}", userId)
                .header("Authorization", bearer("users.read"))).andReturn();
        Map<String, Object> view =
                json.readValue(result.getResponse().getContentAsString(), Map.class);
        Map<String, Object> client = (Map<String, Object>) view.get("client");
        return UUID.fromString((String) client.get("profileId"));
    }

    private UUID fieldIdOf(MvcResult defined) throws Exception {
        assertThat(defined.getResponse().getStatus()).isEqualTo(201);
        return UUID.fromString((String) json.readValue(
                defined.getResponse().getContentAsString(), Map.class).get("fieldId"));
    }

    private String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private String bearer(String... permissions) {
        return "Bearer " + TestTokens.forStaff(tenant, UUID.randomUUID(), permissions);
    }
}
