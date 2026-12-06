package com.taskhub.tasks.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Request body for {@code POST /api/v1/projects}. Only client-controlled fields: no id, version or timestamps. */
record CreateProjectRequest(
        @NotNull @Pattern(regexp = "[A-Z]{2,10}", message = "must be 2-10 uppercase letters")
        String key,

        @NotBlank @Size(max = 100) String name,
        @Size(max = 10_000) String description) {}
