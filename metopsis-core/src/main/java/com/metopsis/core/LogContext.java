package com.metopsis.core;

import java.util.Map;
import org.slf4j.MDC;

/**
 * The values that a program adds to its log lines with SLF4J's MDC. They belong to one thread, so the threads of a run
 * take over those of the thread that started it. Never fails, whatever the program logs with: a run must not depend on
 * it.
 */
final class LogContext {

    /** Null if there are none, or if the logger doesn't support them. */
    private final Map<String, String> values = valuesOfThisThread();

    private LogContext() {}

    static LogContext ofThisThread() {
        return new LogContext();
    }

    private static Map<String, String> valuesOfThisThread() {
        try {
            return MDC.getCopyOfContextMap();
        } catch (Throwable e) {
            return null;
        }
    }

    /** For a thread that does nothing else. */
    Runnable around(Runnable action) {
        return () -> {
            take();
            action.run();
        };
    }

    private void take() {
        try {
            if (values == null) {
                // A new thread can have inherited some.
                MDC.clear();
            } else {
                MDC.setContextMap(values);
            }
        } catch (Throwable e) {
            // Then the lines go without them.
        }
    }
}
