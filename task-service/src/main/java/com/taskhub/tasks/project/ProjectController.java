package com.taskhub.tasks.project;

import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

/** HTTP adapter: maps requests to service calls and results to status codes. No business logic here. */
@RestController
@RequestMapping("/api/v1/projects")
class ProjectController {

    private final ProjectService projectService;

    ProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    @PostMapping
    ResponseEntity<ProjectResponse> create(
            @Valid @RequestBody CreateProjectRequest request, UriComponentsBuilder uriBuilder) {
        ProjectResponse created = projectService.create(request);
        URI location = uriBuilder.path("/api/v1/projects/{id}").build(created.id());
        return ResponseEntity.created(location).body(created);
    }

    /**
     * Page number and size come from {@code page}/{@code size} (defaults and the 100 cap are configured in
     * application.yaml). A {@code sort} parameter is accepted but ignored: the service applies a fixed order.
     */
    @GetMapping
    PagedModel<ProjectResponse> list(Pageable pageable) {
        return new PagedModel<>(projectService.list(pageable));
    }

    @GetMapping("/{id}")
    ProjectResponse get(@PathVariable UUID id) {
        return projectService.get(id);
    }

    @PatchMapping("/{id}")
    ProjectResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateProjectRequest request) {
        return projectService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        projectService.delete(id);
    }
}
