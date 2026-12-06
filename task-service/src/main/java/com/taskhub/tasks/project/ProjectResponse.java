package com.taskhub.tasks.project;

import java.time.Instant;
import java.util.UUID;

/**
 * What the API returns for a project. {@code version} is exposed so clients can send it back on updates
 * (optimistic locking, Task 3).
 */
record ProjectResponse(
        UUID id, String key, String name, String description, Instant createdAt, Instant updatedAt, long version) {

    static ProjectResponse from(Project project) {
        return new ProjectResponse(
                project.getId(),
                project.getProjectKey(),
                project.getName(),
                project.getDescription(),
                project.getCreatedAt(),
                project.getUpdatedAt(),
                project.getVersion());
    }
}
