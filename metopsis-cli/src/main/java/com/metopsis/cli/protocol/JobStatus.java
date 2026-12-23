package com.metopsis.cli.protocol;

/** Where a job in the list is. Unlike the engine, the service also knows jobs of earlier runs. */
public enum JobStatus {
    /** Waits for its turn. */
    WAITING,
    /** FFmpeg is working. */
    RUNNING,
    /** A stop was asked for, and FFmpeg is finishing its files. */
    STOPPING,
    /** FFmpeg did everything. */
    COMPLETED,
    /** Stopped by the user: the files are shorter, but playable. */
    STOPPED,
    /** Stopped by the user, but the files weren't completed properly. */
    ABORTED,
    /** Taken off by the user before it started. */
    CANCELLED,
    /** FFmpeg failed or could not be started. */
    FAILED,
    /** The service ended before the job did. Its file may be incomplete. */
    INTERRUPTED;

    /** Whether the job is over. */
    public boolean isFinished() {
        return this != WAITING && this != RUNNING && this != STOPPING;
    }
}
