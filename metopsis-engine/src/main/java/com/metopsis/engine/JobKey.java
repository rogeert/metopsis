package com.metopsis.engine;

/**
 * Your own identity of a job, such as the number of its row in a database. With it, {@link JobEngine#find(JobKey)} finds
 * the job.
 *
 * @param value anything that isn't blank
 */
public record JobKey(String value) {

    /** Checks that the value isn't blank. */
    public JobKey {
        if (value.isBlank()) {
            throw new IllegalArgumentException("The key of a job must not be blank.");
        }
    }

    /** Only the value. */
    @Override
    public String toString() {
        return value;
    }
}
