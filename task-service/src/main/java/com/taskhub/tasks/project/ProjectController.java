package com.taskhub.tasks.project;

import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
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

    @GetMapping("/{id}")
    ProjectResponse get(@PathVariable UUID id) {
        return projectService.get(id);
    }
}
