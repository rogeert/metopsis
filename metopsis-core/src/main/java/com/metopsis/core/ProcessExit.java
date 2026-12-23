package com.metopsis.core;

import java.time.Duration;
import java.util.List;

/**
 * How a process ended.
 *
 * @param stopRequested whether Metopsis was asked to stop it while it was running
 * @param forced whether it had to be killed
 * @param fatal whether it logged a fatal error, which means failure whatever the exit code
 * @param errors the last errors it logged, oldest first
 */
record ProcessExit(
        int code, boolean stopRequested, boolean forced, boolean fatal, List<String> errors, Duration elapsed) {

    private static final int SUCCESS = 0;

    boolean isClean() {
        return code == SUCCESS && !forced && !fatal;
    }
}
