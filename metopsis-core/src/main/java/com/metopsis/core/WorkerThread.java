package com.metopsis.core;

import java.util.Locale;

/** The threads that Metopsis starts, so that they can be recognised in a thread dump. */
enum WorkerThread {
    /** Reads stdout. */
    OUTPUT,
    /** Reads stderr. */
    LOG,
    /** Handles the end of a process. */
    EXIT,
    /** Stops a process. */
    STOP,
    /** Calls the progress listener. */
    PROGRESS,
    /** Stops a process when the JVM exits. */
    SHUTDOWN;

    private static final String PREFIX = "metopsis-";

    String threadName() {
        return PREFIX + name().toLowerCase(Locale.ROOT);
    }
}
