package com.metopsis.api.job;

import lombok.NonNull;

import java.time.Instant;
import java.util.UUID;

public interface JobDetail extends Comparable<JobDetail> {

    /**
     * Unique identifier of the job.
     *
     * @return job UUID
     */
    UUID getId();

    /**
     * Category/type of the job used for routing to the appropriate executor.
     *
     * @return job type
     */
    JobType getType();

    /**
     * Current lifecycle state of the job.
     *
     * @return job state
     */
    JobState getState();


    JobPriority getPriority();

    void updateState(@NonNull JobState newState);

    /**
     * Timestamp when the job instance was created.
     *
     * @return creation instant
     */
    Instant getCreatedAt();

    /**
     * Timestamp when the job entered a running/queued state, if applicable.
     *
     * @return start instant, or null if not started
     */
    Instant startedAt();

    /**
     * Timestamp when the job completed successfully, failed, or was cancelled, if applicable.
     *
     * @return completion instant, or null if not completed
     */
    Instant completedAt();

    /**
     * Error encountered during job execution, if any.
     *
     * @return throwable representing the failure cause, or null if none
     */
    Throwable getError();

    /**
     * Compares jobs by priority so that higher priority values are ordered first.
     *
     * @param o the other job
     * @return comparison result
     */
    @Override
    default int compareTo(@NonNull JobDetail o) {
        return o.getPriority().compareTo(getPriority());
    }
}
