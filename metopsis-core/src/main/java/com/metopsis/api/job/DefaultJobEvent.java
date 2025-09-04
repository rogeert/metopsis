package com.metopsis.api.job;

import lombok.NonNull;

/**
 * Default set of job-related events emitted by the system.
 * These can be published to notify listeners about lifecycle changes and significant updates.
 */
public enum DefaultJobEvent implements JobEvent {
    /** Job instance created. */
    CREATE("CREATE"),

    QUEUE("QUEUE"),
    /** Job started processing. */
    START("START"),
    /** Job emitted a progress update. */
    PROGRESS_UPDATE("PROGRESS_UPDATE"),
    /** Job completed successfully. */
    COMPLETE("COMPLETE"),
    /** Job failed with an error. */
    FAIL("FAIL"),
    /** Job was cancelled by user/system. */
    CANCEL("CANCEL"),
    /** Job priority changed. */
    CHANGE_PRIORITY("CHANGE_PRIORITY"),;

    private final String name;

    DefaultJobEvent(@NonNull final String name) {
        this.name = name;
    }

    /**
     * Returns the symbolic name of the event.
     */
    @Override
    public String getName() {
        return name;
    }
}
