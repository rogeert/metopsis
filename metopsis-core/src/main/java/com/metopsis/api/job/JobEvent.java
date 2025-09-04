package com.metopsis.api.job;

/**
 * Represents a domain event emitted by a Job lifecycle or execution, such as state changes or progress updates.
 * Implementations should provide a stable, comparable name that uniquely identifies the event type within the system.
 *
 * <p>This interface is intentionally minimal to allow lightweight event definitions across modules.</p>
 *
 * @author ffmpie
 * @since 1.0
 */
public interface JobEvent {

    /**
     * Returns the unique, stable name of this event.
     * Implementations should avoid dynamic values to ensure consistent comparisons and listener filtering.
     *
     * @return the event name, never null
     */
    String getName();

    /**
     * Convenience method to compare this event with another based on their names.
     *
     * @param event another event to compare with (must not be null)
     * @return true if both events have the same {@link #getName()} value; false otherwise
     */
    default boolean isEqualTo(JobEvent event) {
        return this.getName().equals(event.getName());
    }
}
