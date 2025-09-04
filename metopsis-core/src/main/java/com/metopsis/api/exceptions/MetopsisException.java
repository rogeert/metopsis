package com.metopsis.api.exceptions;

/**
 * Base runtime exception for Metopsis core-related errors.
 * This exception is used to indicate issues that occur within the Metopsis framework,
 * such as configuration errors, job processing failures, or other unexpected conditions.
 */
public class MetopsisException extends RuntimeException {

    /**
     * Creates a new exception with a message.
     *
     * @param message error message
     */
    public MetopsisException(String message) {
        super(message);
    }

    /**
     * Creates a new exception with a message and cause.
     *
     * @param message error message
     * @param cause   root cause
     */
    public MetopsisException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Creates a new exception with a cause.
     *
     * @param cause root cause
     */
    public MetopsisException(Throwable cause) {
        super(cause);
    }

    /**
     * Creates a new exception with full configuration.
     */
    public MetopsisException(String message, Throwable cause, boolean enableSuppression, boolean writableStackTrace) {
        super(message, cause, enableSuppression, writableStackTrace);
    }
}
