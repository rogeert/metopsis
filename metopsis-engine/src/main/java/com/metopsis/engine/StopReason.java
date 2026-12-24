package com.metopsis.engine;

/**
 * Why a job ended early. The first reason counts: a job that a user has stopped stays so if the engine is closed.
 *
 * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
 */
public enum StopReason {
    /** {@link Job#stop()} or {@link JobEngine#stopAll()} was called. */
    REQUESTED,
    /** FFmpeg ran as long as {@link JobRequest#withTimeLimit} allows. */
    TIME_LIMIT,
    /** The engine was closed, or the program ended. */
    ENGINE_CLOSED,
    /** Its {@link TaskSource} said that the job is no longer wanted, by a {@code CancellationException}. */
    WITHDRAWN,
    /** A job that it needs didn't complete; {@link JobSnapshot#brokenDependency()} names it. */
    DEPENDENCY
}
