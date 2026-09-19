package com.virtue.people.domain.field;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.security.TenantContext;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * The gym's own fields, and the answers people give to them.
 *
 * <h2>Required applies going forward, never backwards</h2>
 * A gym that decides today it wants everyone's blood type has not thereby made
 * every existing member invalid (spec FR-042). Requiring it stops the next
 * registration that omits it; it does not reach back and break the records of
 * people who joined before anyone thought to ask.
 */
@Service
public class PersonFieldService {

    private final PersonFieldRepository fields;
    private final PersonFieldValueRepository values;
    private final ObjectMapper json;

    public PersonFieldService(PersonFieldRepository fields, PersonFieldValueRepository values,
            ObjectMapper json) {
        this.fields = fields;
        this.values = values;
        this.json = json;
    }

    @Transactional
    public PersonField define(String name, String label, FieldType type, List<String> options,
            boolean required, boolean visible, boolean editable, Integer displayOrder) {
        if (type == FieldType.SINGLE_CHOICE && (options == null || options.isEmpty())) {
            throw ApiException.ruleViolated("A choice field needs the choices people may pick.");
        }
        if (type != FieldType.SINGLE_CHOICE && options != null && !options.isEmpty()) {
            // Options on a date field are noise some later reader would try to
            // honour.
            throw ApiException.ruleViolated("Only a choice field may carry options.");
        }

        try {
            return fields.saveAndFlush(PersonField.define(TenantContext.require(), name, label,
                    type, options == null ? null : json.writeValueAsString(options),
                    required, visible, editable, displayOrder));
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict(ErrorTypes.FIELD_NAME_TAKEN, "Field already exists",
                    "This gym already has a field with that internal name.");
        }
    }

    @Transactional
    public PersonField update(UUID fieldId, String label, Boolean required, Boolean visible,
            Boolean editable, Integer displayOrder) {
        PersonField field = require(fieldId);
        field.update(label, required, visible, editable, displayOrder);
        return field;
    }

    @Transactional
    public PersonField deactivate(UUID fieldId) {
        PersonField field = require(fieldId);
        field.deactivate();
        return field;
    }

    @Transactional
    public PersonField activate(UUID fieldId) {
        PersonField field = require(fieldId);
        field.activate();
        return field;
    }

    @Transactional(readOnly = true)
    public List<PersonField> list(ActivationStatus status) {
        UUID tenantId = TenantContext.require();
        return status == null
                ? fields.findByTenantIdOrderByDisplayOrderAscNameAsc(tenantId)
                : fields.findByTenantIdAndStatusOrderByDisplayOrderAscNameAsc(tenantId, status);
    }

    /** What one person has answered, by internal field name. */
    @Transactional(readOnly = true)
    public Map<String, String> valuesFor(UUID userId) {
        UUID tenantId = TenantContext.require();
        Map<UUID, String> namesById = fields.findByTenantIdOrderByDisplayOrderAscNameAsc(tenantId)
                .stream()
                .collect(Collectors.toMap(PersonField::getId, PersonField::getName));

        return values.findByUserIdAndTenantId(userId, tenantId).stream()
                .filter(value -> namesById.containsKey(value.getFieldId()))
                .collect(Collectors.toMap(
                        value -> namesById.get(value.getFieldId()),
                        value -> value.getValue() == null ? "" : value.getValue()));
    }

    /**
     * Records what someone answered, checking each value against the field that
     * defines it.
     *
     * @param registering true when the person is being created, which is when
     *     required fields must be satisfied
     */
    @Transactional
    public void record(UUID userId, Map<String, String> answers, boolean registering) {
        UUID tenantId = TenantContext.require();
        Map<String, PersonField> byName =
                fields.findByTenantIdAndStatusOrderByDisplayOrderAscNameAsc(
                                tenantId, ActivationStatus.ACTIVE).stream()
                        .collect(Collectors.toMap(
                                field -> field.getName().toLowerCase(Locale.ROOT),
                                Function.identity()));

        Map<String, String> given = answers == null ? Map.of() : answers;

        for (Map.Entry<String, String> answer : given.entrySet()) {
            PersonField field = byName.get(answer.getKey().toLowerCase(Locale.ROOT));
            if (field == null) {
                throw ApiException.ruleViolated(
                        "This gym has no active field called " + answer.getKey() + ".");
            }
            if (!field.isVisible()) {
                throw ApiException.ruleViolated(
                        "The field " + field.getName() + " is not being collected.");
            }
            store(tenantId, userId, field, answer.getValue());
        }

        if (registering) {
            requireMandatoryAnswers(byName.values(), given);
        }
    }

    private void requireMandatoryAnswers(java.util.Collection<PersonField> active,
            Map<String, String> given) {
        List<String> missing = active.stream()
                .filter(PersonField::isRequired)
                .filter(PersonField::isVisible)
                .filter(field -> given.keySet().stream()
                        .noneMatch(key -> key.equalsIgnoreCase(field.getName())))
                .map(PersonField::getLabel)
                .toList();

        if (!missing.isEmpty()) {
            throw ApiException.ruleViolated("These fields are required: " + String.join(", ", missing));
        }
    }

    private void store(UUID tenantId, UUID userId, PersonField field, String value) {
        validate(field, value);
        Optional<PersonFieldValue> existing =
                values.findByUserIdAndFieldIdAndTenantId(userId, field.getId(), tenantId);

        if (existing.isPresent()) {
            if (!field.isEditable()) {
                throw ApiException.ruleViolated(
                        "The field " + field.getName() + " cannot be changed once recorded.");
            }
            existing.get().change(value);
            return;
        }
        values.save(PersonFieldValue.record(tenantId, userId, field.getId(), value));
    }

    private void validate(PersonField field, String value) {
        if (value == null || value.isBlank()) {
            if (field.isRequired()) {
                throw ApiException.ruleViolated(field.getLabel() + " is required.");
            }
            return;
        }
        switch (field.getType()) {
            case NUMBER -> parseNumber(field, value);
            case DATE -> parseDate(field, value);
            case BOOLEAN -> parseBoolean(field, value);
            case SINGLE_CHOICE -> requireOneOfTheChoices(field, value);
            case TEXT -> {
                // Anything printable; the gym decides what it means.
            }
        }
    }

    private void parseNumber(PersonField field, String value) {
        try {
            Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw ApiException.ruleViolated(field.getLabel() + " must be a number.");
        }
    }

    private void parseDate(PersonField field, String value) {
        try {
            LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw ApiException.ruleViolated(field.getLabel() + " must be a date (YYYY-MM-DD).");
        }
    }

    private void parseBoolean(PersonField field, String value) {
        if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
            throw ApiException.ruleViolated(field.getLabel() + " must be true or false.");
        }
    }

    private void requireOneOfTheChoices(PersonField field, String value) {
        List<String> choices = choicesOf(field);
        if (!choices.contains(value)) {
            throw ApiException.ruleViolated(
                    field.getLabel() + " must be one of: " + String.join(", ", choices));
        }
    }

    public List<String> choicesOf(PersonField field) {
        if (field.getOptions() == null) {
            return List.of();
        }
        return json.readValue(field.getOptions(), new TypeReference<List<String>>() { });
    }

    private PersonField require(UUID fieldId) {
        return fields.findByIdAndTenantId(fieldId, TenantContext.require())
                .orElseThrow(() -> ApiException.notFound("That field"));
    }
}
