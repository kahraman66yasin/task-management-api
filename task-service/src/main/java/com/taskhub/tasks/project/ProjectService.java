package com.taskhub.tasks.project;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Project use cases. Owns the transaction boundary and the business rules; takes and returns DTOs so the
 * {@link Project} entity never escapes this layer.
 */
@Service
@Transactional(readOnly = true)
class ProjectService {

    /** Server-defined list order (SPEC.md): oldest first, id as tie-break. Clients cannot change it. */
    private static final Sort FIXED_ORDER = Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id"));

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

    /** Keeps only the client's page number and size; the order is always {@link #FIXED_ORDER}. */
    Page<ProjectResponse> list(Pageable pageable) {
        Pageable fixedOrder = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), FIXED_ORDER);
        return projects.findAll(fixedOrder).map(ProjectResponse::from);
    }

    /**
     * The version check runs before any field is applied, so a stale request changes nothing, even one without
     * fields. If another transaction commits between this check and the flush, Hibernate's {@code @Version} check
     * fails the UPDATE and Spring raises an {@code OptimisticLockingFailureException}, which the API maps to 409.
     * Flushing here, rather than at commit, makes the response carry the new {@code version} and
     * {@code updatedAt}.
     */
    @Transactional
    ProjectResponse update(UUID id, UpdateProjectRequest request) {
        Project project = projects.findById(id).orElseThrow(() -> new ProjectNotFoundException(id));
        if (project.getVersion() != request.version()) {
            throw new StaleProjectVersionException(id, request.version(), project.getVersion());
        }
        project.update(request.name(), request.description());
        projects.flush();
        return ProjectResponse.from(project);
    }

    @Transactional
    void delete(UUID id) {
        Project project = projects.findById(id).orElseThrow(() -> new ProjectNotFoundException(id));
        projects.delete(project);
    }
}
