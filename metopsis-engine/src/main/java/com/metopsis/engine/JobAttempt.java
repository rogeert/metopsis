package com.metopsis.engine;

import com.metopsis.core.RunLog;
import java.util.Objects;
import java.util.Optional;

/**
 * One attempt to run a job. A job without retries has at most one.
 *
 * <p>A minor version may add components, so the constructor and record patterns can change; the accessors stay.
 *
 * @param number counts from 1
 * @param log what ran and what FFmpeg wrote; empty if FFmpeg never started
 * @param failure why it failed; empty if it goes on, completed or was stopped
 */
public record JobAttempt(int number, Optional<RunLog> log, Optional<JobFailure> failure) {

    public JobAttempt {
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(failure, "failure");
    }
}
