package com.taskhub.tasks.common;

import java.io.Serial;

/** A requested resource does not exist. Mapped to HTTP 404 by {@link ApiExceptionHandler}. */
public abstract class NotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    protected NotFoundException(String message) {
        super(message);
    }
}
