package com.metopsis.engine;

import java.util.Objects;
import java.util.Optional;

/**
 * A job that another one needs, as {@link JobSnapshot#dependencies()} shows it.
 *
 * @param id the number of the needed job
 * @param name its name
 * @param key its key, if it has one
 * @param end how it ended; empty if it hadn't yet
 */
public record JobDependency(JobId id, String name, Optional<JobKey> key, Optional<JobState> end) {

    public JobDependency {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(key, "key");
        if (end.isPresent() && !end.get().isFinished()) {
            throw new IllegalArgumentException("A job that is " + end.get() + " hasn't ended.");
        }
    }

    static JobDependency on(JobSnapshot job) {
        return new JobDependency(
                job.id(), job.name(), job.key(), Optional.of(job.state()).filter(JobState::isFinished));
    }

    boolean isBroken() {
        return end.isPresent() && end.get() != JobState.COMPLETED;
    }
}
