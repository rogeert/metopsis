package com.metopsis.engine;

import com.metopsis.core.FFmpegCommand;
import java.util.concurrent.CountDownLatch;

/**
 * A job in a {@link JobEngine}: look at it, wait for it or stop it.
 *
 * <p>All methods can be called from any thread, also after the engine was closed or no longer lists the job.
 */
public final class Job {

    private final JobTable table;
    private final JobId id;
    private final FFmpegCommand command;
    private final CountDownLatch ended = new CountDownLatch(1);

    /** Only the table reads and changes it, under its lock. */
    private JobSnapshot current;

    Job(JobTable table, JobSnapshot first, FFmpegCommand command) {
        this.table = table;
        this.id = first.id();
        this.current = first;
        this.command = command;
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
     */
    public JobSnapshot await() throws InterruptedException {
        ended.await();
        return snapshot();
    }

    /**
     * Stops the job without waiting for its end. A job that waits for its turn is cancelled. One that is running gets
     * 10 seconds to finish its files. Does nothing if the job has ended or is already stopping.
     */
    public void stop() {
        table.stop(this);
    }

    FFmpegCommand command() {
        return command;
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
