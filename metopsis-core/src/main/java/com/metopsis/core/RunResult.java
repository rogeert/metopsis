package com.metopsis.core;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * How a run ended. A run that failed has no result: it throws a {@link FFmpegFailedException}.
 *
 * <p>A minor version may add components, so the constructor and record patterns can change; the accessors stay.
 *
 * @param ending whether it completed or was stopped
 * @param elapsed how long it took
 * @param lastProgress the last progress; empty if FFmpeg never reported any
 * @param errors the last errors that FFmpeg logged, oldest first. A completed run can have some, for example because
 *     the input is damaged
 */
public record RunResult(Ending ending, Duration elapsed, Optional<Progress> lastProgress, List<String> errors) {

    /** Copies the errors and checks that nothing is null. */
    public RunResult {
        Objects.requireNonNull(ending, "ending");
        Objects.requireNonNull(elapsed, "elapsed");
        Objects.requireNonNull(lastProgress, "lastProgress");
        errors = List.copyOf(errors);
    }

    /** The ways a run can end without failing. */
    public enum Ending {
        /** FFmpeg did everything. */
        COMPLETED,
        /** FFmpeg was stopped and finished its files properly: they are shorter, but playable. */
        STOPPED,
        /** FFmpeg was stopped, but didn't finish its files properly: they may be unusable. */
        ABORTED
    }
}
