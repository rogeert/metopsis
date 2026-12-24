package com.metopsis.engine;

import com.metopsis.core.FFmpegTask;

/** Makes the task of a job when its turn comes. See {@link JobRequest#of(String, TaskSource)}. */
@FunctionalInterface
public interface TaskSource {

    /**
     * Called on a thread of its own, just before FFmpeg starts. The job is still {@link JobState#QUEUED}, but has its
     * turn. This is the place to save that it starts.
     *
     * <p>Closing the engine interrupts this and waits until it returns. Stopping the job doesn't interrupt it: the job
     * is cancelled at once, and what this returns is ignored. If the program exits without closing the engine, this
     * isn't interrupted, but may be cut off.
     *
     * <p>Don't wait for another job in here: that job may need this one, or its turn. Use
     * {@link JobRequest#withDependencies(Job...)} instead.
     *
     * @return what FFmpeg runs
     * @throws java.util.concurrent.CancellationException if the job is no longer wanted. It is then cancelled, with
     *     {@link StopReason#WITHDRAWN}
     * @throws Exception if the task can't be made. FFmpeg doesn't start, and the job fails, or is tried again if it has
     *     {@linkplain JobRequest#withRetries(int, java.time.Duration) retries} left
     */
    FFmpegTask prepare() throws Exception;
}
