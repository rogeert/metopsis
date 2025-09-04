package com.metopsis.impl.pubsub;

import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobEvent;
import com.metopsis.api.job.pubsub.EventPublisher;
import lombok.NonNull;

public interface FfmpegJobEventPublisher extends EventPublisher<FfmpegJobEventListener, Job> {

    /**
     * Publishes an event synchronously to all registered listeners that are eligible to run
     * according to their configured throttling interval.
     *
     * @param event the event being published, must not be null
     * @param job the job associated with the event, must not be null
     */
    void publish(@NonNull JobEvent event, @NonNull Job job);

    /**
     * Publishes an event asynchronously to all registered listeners that are eligible to run
     * according to their configured throttling interval.
     *
     * @param event the event being published, must not be null
     * @param job the job associated with the event, must not be null
     */
    void publishAsync(@NonNull JobEvent event, @NonNull Job job);
}
