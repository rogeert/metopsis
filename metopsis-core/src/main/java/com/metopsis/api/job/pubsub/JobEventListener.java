package com.metopsis.api.job.pubsub;


import com.metopsis.api.command.Command;
import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobEvent;

/**
 * A listener interface for handling job events.
 *
 * @param <T> the type of job this listener handles
 */
@FunctionalInterface
public interface JobEventListener<T extends Job> {

    /**
     * Handles an incoming event for a specific job.
     * Implementations should return quickly; long-running work should be offloaded.
     *
     * @param event the event that occurred
     * @param job the job associated with the event
     */
    void onEvent(JobEvent event, T job);
}
