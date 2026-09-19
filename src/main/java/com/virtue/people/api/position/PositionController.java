package com.virtue.people.api.position;

import com.virtue.people.domain.person.ActivationStatus;
import com.virtue.people.domain.position.Position;
import com.virtue.people.domain.position.PositionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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

/** The gym's job titles. Never deleted; withdrawn ones are deactivated. */
@RestController
@RequestMapping("/api/v1/positions")
public class PositionController {

    private final PositionService positions;

    public PositionController(PositionService positions) {
        this.positions = positions;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('positions.write')")
    public PositionResponse create(@Valid @RequestBody PositionRequest request) {
        return PositionResponse.of(positions.create(request.name(), request.description(),
                request.department()));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('positions.read')")
    public List<PositionResponse> list(@RequestParam(required = false) ActivationStatus status) {
        return positions.list(status).stream().map(PositionResponse::of).toList();
    }

    @GetMapping("/{positionId}")
    @PreAuthorize("hasAuthority('positions.read')")
    public PositionResponse find(@PathVariable UUID positionId) {
        return PositionResponse.of(positions.find(positionId));
    }

    @PatchMapping("/{positionId}")
    @PreAuthorize("hasAuthority('positions.write')")
    public PositionResponse update(@PathVariable UUID positionId,
            @RequestBody PositionRequest request) {
        return PositionResponse.of(positions.update(positionId, request.name(),
                request.description(), request.department()));
    }

    @PostMapping("/{positionId}/deactivate")
    @PreAuthorize("hasAuthority('positions.write')")
    public PositionResponse deactivate(@PathVariable UUID positionId) {
        return PositionResponse.of(positions.deactivate(positionId));
    }

    @PostMapping("/{positionId}/activate")
    @PreAuthorize("hasAuthority('positions.write')")
    public PositionResponse activate(@PathVariable UUID positionId) {
        return PositionResponse.of(positions.activate(positionId));
    }

    public record PositionRequest(@NotBlank String name, String description, String department) {
    }

    public record PositionResponse(UUID positionId, String name, String description,
            String department, ActivationStatus status) {

        static PositionResponse of(Position position) {
            return new PositionResponse(position.getId(), position.getName(),
                    position.getDescription(), position.getDepartment(), position.getStatus());
        }
    }
}
