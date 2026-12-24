package com.metopsis.engine;

import java.util.function.Function;

/** Tells what other code has thrown. Its exceptions can fail too when they are printed, and the job must still end. */
final class ThrownProblem {

    private ThrownProblem() {}

    /**
     * Logs a problem and describes it.
     *
     * @return the description, or only the type of the problem if it can't be described
     */
    static String logAndDescribe(Throwable problem, Runnable log, Function<Throwable, String> description) {
        try {
            log.run();
        } catch (Throwable e) {
            // The description may still work.
        }
        try {
            return description.apply(problem);
        } catch (Throwable e) {
            return problem.getClass().getName();
        }
    }
}
