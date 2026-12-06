package com.taskhub.tasks.project;

import com.taskhub.tasks.common.ConflictException;
import java.io.Serial;

class ProjectKeyAlreadyExistsException extends ConflictException {

    @Serial
    private static final long serialVersionUID = 1L;

    ProjectKeyAlreadyExistsException(String key) {
        super("A project with key '" + key + "' already exists.");
    }
}
