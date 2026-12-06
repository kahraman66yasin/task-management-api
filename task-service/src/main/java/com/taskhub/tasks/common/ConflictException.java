package com.taskhub.tasks.common;

import java.io.Serial;

/** The request conflicts with the current state of a resource. Mapped to HTTP 409 by {@link ApiExceptionHandler}. */
public abstract class ConflictException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    protected ConflictException(String message) {
        super(message);
    }
}
