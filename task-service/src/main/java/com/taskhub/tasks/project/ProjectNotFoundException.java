package com.taskhub.tasks.project;

import com.taskhub.tasks.common.NotFoundException;
import java.io.Serial;
import java.util.UUID;

public class ProjectNotFoundException extends NotFoundException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ProjectNotFoundException(UUID id) {
        super("Project " + id + " does not exist.");
    }
}
