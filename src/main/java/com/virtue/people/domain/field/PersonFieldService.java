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
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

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

    @Transactional(readOnly = true)
    public List<PersonField> askedWhenRegistering() {
        return list(ActivationStatus.ACTIVE).stream()
                .filter(PersonField::isRequired)
                .filter(PersonField::isVisible)
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, String> answersAsked(Map<String, String> given) {
        Map<String, String> answers = new TreeMap<>();
        for (PersonField field : askedWhenRegistering()) {
            String answer = given == null ? null : given.get(field.getName());
            answers.put(field.getName(), answer == null ? "" : answer.strip());
        }
        return answers;
    }

    @Transactional(readOnly = true)
    public Map<String, String> problemsRegistering(Map<String, String> answers) {
        Map<String, String> problems = new TreeMap<>();
        for (PersonField field : askedWhenRegistering()) {
            problemWith(field, answers.get(field.getName())).ifPresent(p -> problems.put(field.getName(), p));
        }
        return problems;
    }

    @Transactional
    public void recordAccepted(UUID userId, Map<String, String> answers) {
        UUID tenantId = TenantContext.require();
        for (PersonField field : list(ActivationStatus.ACTIVE)) {
            String answer = answers.get(field.getName());
            if (answer != null && problemWith(field, answer).isEmpty()) {
                values.save(PersonFieldValue.record(tenantId, userId, field.getId(), answer));
            }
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
        problemWith(field, value).ifPresent(problem -> {
            throw ApiException.ruleViolated(field.getLabel() + " " + problem
                    + (problem.startsWith("must be one of") ? "" : "."));
        });
    }

    private Optional<String> problemWith(PersonField field, String value) {
        if (value == null || value.isBlank()) {
            return field.isRequired() ? Optional.of("is required") : Optional.empty();
        }
        return switch (field.getType()) {
            case NUMBER -> parses(Double::parseDouble, value) ? Optional.empty() : Optional.of("must be a number");
            case DATE -> parses(LocalDate::parse, value) ? Optional.empty()
                    : Optional.of("must be a date (YYYY-MM-DD)");
            case BOOLEAN -> value.equalsIgnoreCase("true") || value.equalsIgnoreCase("false")
                    ? Optional.empty() : Optional.of("must be true or false");
            case SINGLE_CHOICE -> choicesOf(field).contains(value) ? Optional.empty()
                    : Optional.of("must be one of: " + String.join(", ", choicesOf(field)));
            case TEXT -> Optional.empty();
        };
    }

    private static boolean parses(Function<String, ?> parser, String value) {
        try {
            parser.apply(value);
            return true;
        } catch (NumberFormatException | DateTimeParseException e) {
            return false;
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
