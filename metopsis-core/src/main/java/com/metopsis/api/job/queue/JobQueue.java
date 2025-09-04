package com.metopsis.api.job.queue;

import com.metopsis.api.command.Command;
import com.metopsis.api.job.Job;
import lombok.NonNull;

import java.util.UUID;

/**
 * A queue for managing jobs with a fixed capacity.
 *
 * @param <T> type of job
 */
public interface JobQueue<T extends Job> {

    /**
     * Adds a job to the queue if capacity allows.
     *
     * @param job job to add
     * @return true if added; false if rejected (e.g., capacity reached)
     */
    boolean addJob(@NonNull T job);

    /**
     * Retrieves and removes the next available job, or returns null if none are available.
     *
     * @return next job or null
     */
    T pollJob();

    /**
     * Removes the job with the given id from the queue.
     *
     * @param jobId unique job id
     * @return the removed job or null if not found
     */
    T removeJob(@NonNull UUID jobId);

    /**
     * Returns the job with the given id without removing it.
     *
     * @param id unique job id
     * @return job or null if not found
     */
    T getJob(@NonNull UUID id);

    /**
     * Clears all jobs from the queue.
     */
    void clearQueue();

    /**
     * Returns the current number of jobs in the queue.
     */
    int getQueueSize();

    /**
     * Whether the queue contains no jobs.
     */
    boolean isEmpty();
}
