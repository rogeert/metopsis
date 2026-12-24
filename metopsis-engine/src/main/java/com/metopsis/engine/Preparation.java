package com.metopsis.engine;

import com.metopsis.core.FFmpegTask;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One call of a {@link TaskSource}, on a thread of its own. */
final class Preparation {

    private static final Logger LOG = LoggerFactory.getLogger(Preparation.class);
    private static final String THREAD_NAME = "metopsis-source-";

    /** What came of it. */
    sealed interface Outcome {

        record Ready(FFmpegTask task) implements Outcome {}

        /** The source said that the job no longer waits. */
        record Withdrawn() implements Outcome {}

        record Failed(JobFailure failure) implements Outcome {}
    }

    private final Thread thread;

    /** Only the table uses it, under its lock. */
    private boolean isInterrupted;

    /** @param whenDone called on the thread of the source, whatever happens */
    Preparation(JobId id, TaskSource source, Consumer<Outcome> whenDone) {
        // The thread that gives the turn can be that of another source, whose values are not for this one.
        this.thread = Thread.ofVirtual()
                .name(THREAD_NAME + id)
                .inheritInheritableThreadLocals(false)
                .unstarted(() -> whenDone.accept(call(id, source)));
    }

    void start() {
        thread.start();
    }

    /** Only once, because the source may be tidying up after the first. */
    void interrupt() {
        if (!isInterrupted) {
            isInterrupted = true;
            thread.interrupt();
        }
    }

    boolean isCurrentThread() {
        return thread == Thread.currentThread();
    }

    /** Waits until the source has returned and the job knows about it. */
    void await() throws InterruptedException {
        thread.join();
    }

    private static Outcome call(JobId id, TaskSource source) {
        try {
            FFmpegTask task = source.prepare();
            return new Outcome.Ready(Objects.requireNonNull(task, "The source returned null."));
        } catch (CancellationException e) {
            LOG.debug("Job {} was withdrawn by its source.", id);
            return new Outcome.Withdrawn();
        } catch (Throwable e) {
            // Also for an Error: otherwise the job would never end, and keep its turn for ever.
            return failed(id, e);
        } finally {
            // An interrupt was meant for the source, not for what comes after it.
            Thread.interrupted();
        }
    }

    private static Outcome failed(JobId id, Throwable problem) {
        String reason = ThrownProblem.logAndDescribe(
                problem,
                () -> LOG.warn("The task of job {} couldn't be made.", id, problem),
                thrown -> thrown.getMessage() == null ? thrown.toString() : thrown.getMessage());
        return new Outcome.Failed(new JobFailure(
                "The task of this job couldn't be made, so FFmpeg wasn't started: " + reason
                        + "\nThe log has the details.",
                OptionalInt.empty()));
    }
}
