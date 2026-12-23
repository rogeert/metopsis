package com.metopsis.engine;

/**
 * The number of a job. Each engine counts its jobs from 1.
 *
 * @param value the number, at least 1
 */
public record JobId(long value) {

    static final JobId FIRST = new JobId(1);

    /** Checks the number. */
    public JobId {
        if (value < 1) {
            throw new IllegalArgumentException("The number of a job must be at least 1, but is " + value + ".");
        }
    }

    JobId next() {
        return new JobId(value + 1);
    }

    /** Only the number, as a user would type it. */
    @Override
    public String toString() {
        return Long.toString(value);
    }
}
