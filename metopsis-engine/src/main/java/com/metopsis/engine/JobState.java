package com.metopsis.engine;

import java.util.Set;

/** Where a job is. A job starts as {@link #QUEUED} and ends in exactly one of the finished states. */
public enum JobState {
    /** Waits for its turn or for another attempt, or its task is being made. */
    QUEUED,
    /** FFmpeg is working. */
    RUNNING,
    /** A stop was asked for, and FFmpeg is finishing its files. */
    STOPPING,
    /** Finished: FFmpeg did everything. */
    COMPLETED,
    /** Finished early: the files are shorter, but playable. */
    STOPPED,
    /** Finished early, but the files weren't completed properly: they may be unusable. */
    ABORTED,
    /** Stopped before it started, or between two attempts. */
    CANCELLED,
    /** FFmpeg failed or could not be started. */
    FAILED;

    /** Whether the job is over. A finished state never changes. */
    public boolean isFinished() {
        return next().isEmpty();
    }

    /** Whether something other than FFmpeg ended the job, or is about to. */
    boolean isEarlyEnd() {
        return switch (this) {
            case STOPPING, STOPPED, ABORTED, CANCELLED -> true;
            case QUEUED, RUNNING, COMPLETED, FAILED -> false;
        };
    }

    boolean canBecome(JobState state) {
        return next().contains(state);
    }

    private Set<JobState> next() {
        return switch (this) {
            case QUEUED -> Set.of(RUNNING, CANCELLED, FAILED);
            // Core also stops FFmpeg by itself, when the program exits. A failed job can be tried again.
            case RUNNING -> Set.of(QUEUED, STOPPING, COMPLETED, STOPPED, ABORTED, FAILED);
            // FFmpeg can end by itself just before the stop reaches it.
            case STOPPING -> Set.of(STOPPED, ABORTED, COMPLETED, FAILED);
            case COMPLETED, STOPPED, ABORTED, CANCELLED, FAILED -> Set.of();
        };
    }
}
