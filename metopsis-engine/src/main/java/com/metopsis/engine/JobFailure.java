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

    /** FFmpeg ends with this after a signal, such as Ctrl+C. */
    private static final int AFTER_SIGNAL = 255;

    /** Checks that nothing is null. */
    public JobFailure {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(exitCode, "exitCode");
    }

    /** Whether somebody else stopped FFmpeg. Core then keeps its files, so another attempt couldn't start. */
    boolean isAfterSignal() {
        return exitCode.equals(OptionalInt.of(AFTER_SIGNAL));
    }
}
