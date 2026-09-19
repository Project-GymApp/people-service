package com.virtue.people.api.field;

import com.virtue.people.domain.field.FieldType;
import com.virtue.people.domain.field.PersonField;
import com.virtue.people.domain.field.PersonFieldService;
import com.virtue.people.domain.person.ActivationStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The fields a gym adds to the person record.
 *
 * <p>Values are written through the person, not here — this surface defines what
 * may be asked, and {@code /api/v1/clients} and {@code /api/v1/people} carry the
 * answers.
 */
@RestController
@RequestMapping("/api/v1/person-fields")
public class PersonFieldController {

    private final PersonFieldService fields;

    public PersonFieldController(PersonFieldService fields) {
        this.fields = fields;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('user_fields.write')")
    public FieldResponse define(@Valid @RequestBody DefineFieldRequest request) {
        return response(fields.define(request.name(), request.label(), request.type(),
                request.options(), Boolean.TRUE.equals(request.required()),
                request.visible() == null || request.visible(),
                request.editable() == null || request.editable(),
                request.displayOrder()));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('user_fields.read')")
    public List<FieldResponse> list(@RequestParam(required = false) ActivationStatus status) {
        return fields.list(status).stream().map(this::response).toList();
    }

    @PatchMapping("/{fieldId}")
    @PreAuthorize("hasAuthority('user_fields.write')")
    public FieldResponse update(@PathVariable UUID fieldId,
            @RequestBody UpdateFieldRequest request) {
        return response(fields.update(fieldId, request.label(), request.required(),
                request.visible(), request.editable(), request.displayOrder()));
    }

    /** Answers already recorded survive: they are the gym's data, not the field's. */
    @PostMapping("/{fieldId}/deactivate")
    @PreAuthorize("hasAuthority('user_fields.write')")
    public FieldResponse deactivate(@PathVariable UUID fieldId) {
        return response(fields.deactivate(fieldId));
    }

    @PostMapping("/{fieldId}/activate")
    @PreAuthorize("hasAuthority('user_fields.write')")
    public FieldResponse activate(@PathVariable UUID fieldId) {
        return response(fields.activate(fieldId));
    }

    private FieldResponse response(PersonField field) {
        return new FieldResponse(field.getId(), field.getName(), field.getLabel(), field.getType(),
                fields.choicesOf(field), field.isRequired(), field.isVisible(), field.isEditable(),
                field.getDisplayOrder(), field.getStatus());
    }

    public record DefineFieldRequest(
            /* The stable handle a form binds to, so it is constrained. */
            @NotBlank @Pattern(regexp = "[a-zA-Z][a-zA-Z0-9_]{0,59}",
                    message = "must start with a letter and use letters, digits or underscores")
            String name,
            @NotBlank String label,
            @NotNull FieldType type,
            List<String> options,
            Boolean required,
            Boolean visible,
            Boolean editable,
            Integer displayOrder) {
    }

    public record UpdateFieldRequest(String label, Boolean required, Boolean visible,
            Boolean editable, Integer displayOrder) {
    }

    public record FieldResponse(UUID fieldId, String name, String label, FieldType type,
            List<String> options, boolean required, boolean visible, boolean editable,
            Integer displayOrder, ActivationStatus status) {
    }
}
