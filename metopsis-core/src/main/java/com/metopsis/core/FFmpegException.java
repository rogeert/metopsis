package com.metopsis.core;

/**
 * Something went wrong with FFmpeg or ffprobe. The message says what failed and what to do. A minor version may add
 * another kind.
 */
public sealed class FFmpegException extends RuntimeException
        permits FFmpegUnavailableException, FFmpegFailedException {

    private static final long serialVersionUID = 1L;

    FFmpegException(String message, Throwable cause) {
        super(message, cause);
    }
}
