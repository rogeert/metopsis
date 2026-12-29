package com.metopsis.engine;

import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Starts one run and waits for its end, on a thread of its own, and reports both whatever happens. */
final class JobWorker {

    private static final Logger LOG = LoggerFactory.getLogger(JobWorker.class);
    private static final String THREAD_NAME = "metopsis-job-";

    private JobWorker() {}

    /** @param whenEnded only called if there was a run */
    static void start(JobId id, Supplier<RunStart> starter, Consumer<RunStart> whenStarted,
            Consumer<RunEnd> whenEnded) {
        // The thread that gives the turn can be that of a source, whose values are not for this one.
        Thread.ofVirtual().name(THREAD_NAME + id).inheritInheritableThreadLocals(false)
                .start(JobLogContext.around(id, () -> {
                    RunStart start = start(id, starter);
                    whenStarted.accept(start);
                    if (start instanceof RunStart.Started(ActiveRun run)) {
                        whenEnded.accept(awaitEnd(id, run));
                    }
                }));
    }

    private static RunStart start(JobId id, Supplier<RunStart> starter) {
        try {
            return starter.get();
        } catch (Throwable e) {
            // Also for an Error: otherwise the job would never end, and keep its turn for ever.
            return new RunStart.NotStarted(unexpected(id, e));
        }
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
    private static JobFailure unexpected(JobId id, Throwable problem) {
        String reason = ThrownProblem.logAndDescribe(
                problem, () -> LOG.error("Job {} failed because of an unexpected problem.", id, problem),
                Throwable::toString);
        return new JobFailure(
                "Metopsis had an unexpected problem with this job: " + reason
                        + "\nDon't rely on its output. The log has the details; please report them.",
                OptionalInt.empty());
    }
}
