package com.metopsis.engine;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.slf4j.MDC;

/**
 * Adds the number of a job to everything that is logged for it, with SLF4J's MDC. That itself never fails, whatever the
 * program logs with: a job must not depend on it.
 */
final class JobLogContext {

    /** Users write this in their log pattern, so it must stay the same. */
    static final String KEY = "metopsis.job";

    private JobLogContext() {}

    static Runnable around(JobId id, Runnable action) {
        return () -> run(id, action);
    }

    static void run(JobId id, Runnable action) {
        call(id, () -> {
            action.run();
            return null;
        });
    }

    /** Without the values of the thread, which can belong to another job or to whoever submits one. */
    static <T> T call(JobId id, Supplier<T> action) {
        AtomicReference<Map<String, String>> before = new AtomicReference<>();
        ThrownProblem.logSafely(() -> {
            before.set(MDC.getCopyOfContextMap());
            MDC.clear();
            MDC.put(KEY, id.toString());
        });
        try {
            return action.get();
        } finally {
            ThrownProblem.logSafely(() -> {
                MDC.clear();
                if (before.get() != null) {
                    MDC.setContextMap(before.get());
                }
            });
        }
    }
}
