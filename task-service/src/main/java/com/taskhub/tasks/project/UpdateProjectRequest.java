package com.taskhub.tasks.project;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request body for {@code PATCH /api/v1/projects/{id}}.
 *
 * <p>A missing or {@code null} field means "leave unchanged", so the field constraints accept {@code null} and only
 * apply when a value is sent: {@code @Pattern} rejects a blank name but, unlike {@code @NotBlank}, lets {@code null}
 * through. An empty {@code description} clears it. {@code key} is deliberately absent: it is immutable, and a
 * {@code key} property in the JSON body is ignored. {@code version} is the optimistic-locking token and required.
 */
record UpdateProjectRequest(
        @Size(max = 100) @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank")
        String name,

        @Size(max = 10_000) String description,
        @NotNull Long version) {}
