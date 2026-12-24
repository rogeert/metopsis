package com.metopsis.engine;

/** Why a job ended early. The first reason counts: a job that a user has stopped stays so if the engine is closed. */
public enum StopReason {
    /** {@link Job#stop()} or {@link JobEngine#stopAll()} was called. */
    REQUESTED,
    /** The engine was closed, or the program ended. */
    ENGINE_CLOSED,
    /** Its {@link TaskSource} said that the job is no longer wanted, by a {@code CancellationException}. */
    WITHDRAWN
}
