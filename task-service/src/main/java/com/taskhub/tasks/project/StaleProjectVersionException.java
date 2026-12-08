package com.taskhub.tasks.project;

import com.taskhub.tasks.common.ConflictException;
import java.io.Serial;
import java.util.UUID;

/** The client sent a {@code version} that no longer matches the stored project (optimistic locking). */
class StaleProjectVersionException extends ConflictException {

    @Serial
    private static final long serialVersionUID = 1L;

    StaleProjectVersionException(UUID id, long requestedVersion, long currentVersion) {
        super("Project " + id + " has been modified: version " + requestedVersion + " is stale, current version is "
                + currentVersion + ".");
    }
}
