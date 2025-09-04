package com.metopsis.api.job.pubsub;

import com.metopsis.api.command.Command;
import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobEvent;
import lombok.NonNull;

import java.time.Duration;

/**
 * Interface for publishing job events to registered listeners with optional throttling.
 *
 * @param <T> the type of JobEventListener
 * @param <J> the type of Job
 */
public interface EventPublisher<T extends JobEventListener<J>, J extends Job> extends AutoCloseable {

    /**
     * Registers a listener for the given event with no throttling (every event is delivered).
     *
     * @param event the event type to subscribe to, must not be null
     * @param listener the listener callback, must not be null
     */
    void register(@NonNull JobEvent event, @NonNull T listener);

    /**
     * Registers a listener for the given event with a minimum interval between invocations.
     * If {@code interval} is zero, the listener will be invoked for every published event; otherwise,
     * invocations will be at most once per the specified interval per listener and event.
     *
     * @param event the event type to subscribe to, must not be null
     * @param listener the listener callback, must not be null
     * @param interval the minimum time between invocations for this listener, must not be null
     */
    void register(@NonNull JobEvent event, @NonNull T listener, @NonNull Duration interval);

    /**
     * Unregisters a listener from the given event.
     *
     * @param event the event type to unsubscribe from, must not be null
     * @param listener the previously registered listener, must not be null
     */
    void unregister(@NonNull JobEvent event, @NonNull T listener);

    /**
     * Publishes an event synchronously to all registered listeners that are eligible to run
     * according to their configured throttling interval.
     *
     * @param event the event being published, must not be null
     * @param job the job associated with the event, must not be null
     */
    void publish(@NonNull JobEvent event, @NonNull J job);

    /**
     * Publishes an event asynchronously to all registered listeners that are eligible to run
     * according to their configured throttling interval.
     *
     * @param event the event being published, must not be null
     * @param job the job associated with the event, must not be null
     */
    void publishAsync(@NonNull JobEvent event, @NonNull J job);

    /**
     * Shuts down the event publisher, releasing any resources it holds.
     * This method should be called when the publisher is no longer needed.
     */
    void shutdown();
}