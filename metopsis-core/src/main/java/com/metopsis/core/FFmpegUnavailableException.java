package com.metopsis.core;

/** FFmpeg or ffprobe is missing, too old, or can't be started. */
public final class FFmpegUnavailableException extends FFmpegException {

    private static final long serialVersionUID = 1L;

    FFmpegUnavailableException(String message) {
        this(message, null);
    }

    FFmpegUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
