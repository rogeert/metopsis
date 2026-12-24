package com.metopsis.engine;

import com.metopsis.core.FFmpegProcess;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A job in a {@link JobEngine}: look at it, wait for it or stop it.
 *
 * <p>All methods can be called from any thread, also after the engine was closed or no longer lists the job.
 */
public final class Job {

    private final JobTable table;
    private final JobId id;
    private final JobRequest request;
    private final CountDownLatch ended = new CountDownLatch(1);

    /** Only the table reads and changes it, under its lock. */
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
     * 10 seconds to finish its files. Does nothing if the job has ended or is already stopping.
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

    JobRequest request() {
        return request;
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
