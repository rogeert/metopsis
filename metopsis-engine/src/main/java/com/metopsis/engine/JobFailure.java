package com.metopsis.engine;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * Why a job failed.
 *
 * <p>A minor version may add components, so the constructor and record patterns can change; the accessors stay.
 *
 * @param message what failed and what to do
 * @param exitCode the exit code of FFmpeg; empty if it never ran or its exit code is unknown
 */
public record JobFailure(String message, OptionalInt exitCode) {

    /** Checks that nothing is null. */
    public JobFailure {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(exitCode, "exitCode");
    }
}
