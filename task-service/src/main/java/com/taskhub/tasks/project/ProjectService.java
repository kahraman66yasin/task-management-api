package com.taskhub.tasks.project;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Project use cases. Owns the transaction boundary and the business rules; takes and returns DTOs so the
 * {@link Project} entity never escapes this layer.
 */
@Service
@Transactional(readOnly = true)
class ProjectService {

    private final ProjectRepository projects;

    ProjectService(ProjectRepository projects) {
        this.projects = projects;
    }

    /**
     * The existence check gives callers a clear 409 in the normal case. The UNIQUE constraint in the database
     * still guards the race where two requests pass the check at the same time.
     */
    @Transactional
    ProjectResponse create(CreateProjectRequest request) {
        if (projects.existsByProjectKey(request.key())) {
            throw new ProjectKeyAlreadyExistsException(request.key());
        }
        Project project = projects.save(new Project(request.key(), request.name(), request.description()));
        return ProjectResponse.from(project);
    }

    ProjectResponse get(UUID id) {
        return projects.findById(id).map(ProjectResponse::from).orElseThrow(() -> new ProjectNotFoundException(id));
    }

    Page<ProjectResponse> list(Pageable pageable) {
        throw new UnsupportedOperationException("Issue #3: not implemented yet");
    }

    @Transactional
    ProjectResponse update(UUID id, UpdateProjectRequest request) {
        throw new UnsupportedOperationException("Issue #3: not implemented yet");
    }

    @Transactional
    void delete(UUID id) {
        throw new UnsupportedOperationException("Issue #3: not implemented yet");
    }
}
