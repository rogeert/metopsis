package com.metopsis.core;

import java.time.Duration;
import java.util.List;

/**
 * How a process ended.
 *
 * @param stopRequested whether Metopsis was asked to stop it while it was running
 * @param forced whether it had to be killed
 * @param refused whether it logged a fatal error and never started its work, which is a failure whatever the exit code:
 *     FFmpeg 6.1 ends with 0 if an output exists. Once it works, only the code counts, because the tags of a film can
 *     look like a fatal error
 * @param signalled whether it said that a signal ended it
 * @param errors the last errors it logged, oldest first
 */
record ProcessExit(
        int code, boolean stopRequested, boolean forced, boolean refused, boolean signalled,
        List<String> errors, Duration elapsed) {

    private static final int SUCCESS = 0;

    /**
     * FFmpeg ends with this after a signal, such as Ctrl+C, once it has finished its files. It also stands for "not
     * permitted", for example without a driver for the graphics card.
     */
    private static final int AFTER_SIGNAL = 255;

    boolean isClean() {
        return code == SUCCESS && !forced && !refused;
    }

    /** Whether somebody else stopped FFmpeg. What it has made is then worth keeping, as after a stop. */
    boolean isAfterSignal() {
        return code == AFTER_SIGNAL && signalled;
    }

    /** The same, but what came after the process was given up. */
    ProcessExit abandoned() {
        return new ProcessExit(code, true, true, refused, signalled, errors, elapsed);
    }
}
