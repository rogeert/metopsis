package com.metopsis.engine;

import java.util.OptionalInt;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Waits for the end of one run, on a thread of its own, and reports it whatever happens. */
final class JobWorker {

    private static final Logger LOG = LoggerFactory.getLogger(JobWorker.class);
    private static final String THREAD_NAME = "metopsis-job-";

    private JobWorker() {}

    static void start(JobId id, ActiveRun run, Consumer<RunEnd> whenEnded) {
        Thread.ofVirtual().name(THREAD_NAME + id)
                .start(JobLogContext.around(id, () -> whenEnded.accept(awaitEnd(id, run))));
    }

    private static RunEnd awaitEnd(JobId id, ActiveRun run) {
        try {
            return run.awaitEnd();
        } catch (Throwable e) {
            // Also for an Error: otherwise the job would never end, and keep its turn for ever.
            return new RunEnd.Lost(unexpected(id, e));
        }
    }

    /** For a problem that core doesn't document. The log has its cause, which a snapshot can't hold. */
    static JobFailure unexpected(JobId id, Throwable problem) {
        String reason = ThrownProblem.logAndDescribe(
                problem, () -> LOG.error("Job {} failed because of an unexpected problem.", id, problem),
                Throwable::toString);
        return new JobFailure(
                "Metopsis had an unexpected problem with this job: " + reason
                        + "\nDon't rely on its output. The log has the details; please report them.",
                OptionalInt.empty());
    }
}
