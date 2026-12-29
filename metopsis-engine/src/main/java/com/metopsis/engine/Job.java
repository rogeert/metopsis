package com.metopsis.engine;

import com.metopsis.core.FFmpegProcess;
import com.metopsis.core.RunLog;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A job in a {@link JobEngine}: look at it, wait for it or stop it.
 *
 * <p>All methods can be called from any thread, also after the engine was closed or no longer lists the job.
 */
public final class Job {

    private static final int KEPT_ATTEMPTS = 5;

    private final JobTable table;
    private final JobId id;
    private final JobRequest request;
    private final CountDownLatch ended = new CountDownLatch(1);

    // Only the table reads and changes these, under its lock.
    private final Deque<JobAttempt> pastAttempts = new ArrayDeque<>();
    private JobSnapshot current;

    Job(JobTable table, JobSnapshot first, JobRequest request) {
        this.table = table;
        this.id = first.id();
        this.current = first;
        // Without them, or each job would hold all that were needed before it, for ever.
        this.request = request.withDependencies();
    }

    /** The number of this job. */
    public JobId id() {
        return id;
    }

    /** How the job is right now. */
    public JobSnapshot snapshot() {
        return table.snapshot(this);
    }

    /**
     * Waits for the end and returns how the job ended. This doesn't throw if the job failed: look at the state. An
     * interrupt ends only the waiting; the job goes on.
     *
     * @throws IllegalStateException if the {@link TaskSource} of this job calls it, which would wait for itself
     */
    public JobSnapshot await() throws InterruptedException {
        table.requireOtherThanSourceOf(this);
        ended.await();
        return snapshot();
    }

    /**
     * Waits for the end, but not for ever. The job goes on when the time is up.
     *
     * @param limit how long to wait at most; zero only looks
     * @return how the job ended, or empty if it hasn't by then
     * @throws IllegalArgumentException if the limit is negative
     * @throws IllegalStateException if the {@link TaskSource} of this job calls it, which would wait for itself
     */
    public Optional<JobSnapshot> await(Duration limit) throws InterruptedException {
        if (limit.isNegative()) {
            throw new IllegalArgumentException("The limit must not be negative, but is " + limit + ".");
        }
        table.requireOtherThanSourceOf(this);
        // This conversion takes also a duration that is too long for a long.
        long nanos = TimeUnit.NANOSECONDS.convert(limit);
        return ended.await(nanos, TimeUnit.NANOSECONDS) ? Optional.of(snapshot()) : Optional.empty();
    }

    /**
     * Stops the job without waiting for its end. A job that waits for its turn is cancelled. One that is running gets
     * 10 seconds to finish its files. If FFmpeg is just being started, the job stays {@link JobState#QUEUED} for that
     * moment, and is then stopped. Does nothing if the job has ended or is already stopping.
     */
    public void stop() {
        table.stop(this);
    }

    /**
     * Which process FFmpeg is while the job runs; empty before and after that, or if the system doesn't tell. With it, a
     * program that was ended in the middle can find out later whether FFmpeg still goes on.
     */
    public Optional<FFmpegProcess> process() {
        return table.process(this);
    }

    boolean isIn(JobTable other) {
        return table == other;
    }

    /**
     * The last 5 attempts, oldest first, each with its log. The last one may still be going on. Each call returns what
     * is there at that moment, so ask again to follow a log. Everything is there once the job has ended, also if the
     * engine no longer lists it.
     *
     * <p>Empty if nothing was tried yet, or if the job was cancelled before that.
     */
    public List<JobAttempt> attempts() {
        return table.attempts(this);
    }

    JobRequest request() {
        return request;
    }

    /** @param now the log of the attempt that goes on; empty if none does */
    List<JobAttempt> attempts(Optional<RunLog> now) {
        List<JobAttempt> attempts = new ArrayList<>(pastAttempts);
        if (now.isPresent()) {
            attempts.add(attempt(now, Optional.empty()));
        }
        return List.copyOf(attempts.subList(Math.max(0, attempts.size() - KEPT_ATTEMPTS), attempts.size()));
    }

    /** To be called before the end of the attempt is reported. */
    void addAttempt(Optional<RunLog> log, Optional<JobFailure> failure) {
        if (pastAttempts.size() == KEPT_ATTEMPTS) {
            pastAttempts.removeFirst();
        }
        pastAttempts.addLast(attempt(log, failure));
    }

    private JobAttempt attempt(Optional<RunLog> log, Optional<JobFailure> failure) {
        return new JobAttempt(current.failedAttempts() + 1, log, failure);
    }

    JobSnapshot current() {
        return current;
    }

    void change(JobSnapshot next) {
        current = next;
        if (next.state().isFinished()) {
            ended.countDown();
        }
    }
}
