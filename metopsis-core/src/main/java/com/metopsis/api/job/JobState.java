package com.metopsis.api.job;

/**
 * Lifecycle states for a Job as it moves through the scheduling and execution pipeline.
 * Each state is mutually exclusive and expresses the current status of the job.
 */
public enum JobState {
    /** Job has been created but not yet scheduled for execution. */
    CREATED,

    /** Job is queued and waiting to be executed. */
    QUEUED,

    /** Job is currently running. */
    RUNNING,

    /** Job has completed successfully. */
    COMPLETED,

    /** Job has failed due to an error. */
    FAILED,

    /** Job was cancelled before completion. */
    CANCELLED
}