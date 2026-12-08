package com.taskhub.tasks.project;

/** Request body for {@code PATCH /api/v1/projects/{id}}. */
record UpdateProjectRequest(String name, String description, Long version) {}
