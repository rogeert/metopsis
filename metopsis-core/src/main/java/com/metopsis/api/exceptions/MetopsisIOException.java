package com.metopsis.api.exceptions;

public class MetopsisIOException extends MetopsisException {
    public MetopsisIOException(String message) {
        super(message);
    }

    public MetopsisIOException(String message, Throwable cause) {
        super(message, cause);
    }

    public MetopsisIOException(Throwable cause) {
        super(cause);
    }

    public MetopsisIOException(String message, Throwable cause, boolean enableSuppression, boolean writableStackTrace) {
        super(message, cause, enableSuppression, writableStackTrace);
    }
}
