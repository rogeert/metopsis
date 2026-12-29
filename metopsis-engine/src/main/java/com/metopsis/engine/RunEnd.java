package com.metopsis.engine;

import com.metopsis.core.RunResult;
import java.util.List;
import java.util.Optional;

/** How a run ended. */
sealed interface RunEnd {

    /** It completed or was stopped. */
    record Ended(RunResult result) implements RunEnd {}

    /** Why it failed; empty if it didn't. */
    default Optional<JobFailure> reason() {
        return switch (this) {
            case Ended ended -> Optional.empty();
            case Failed(var failure, var errors, var bySignal) -> Optional.of(failure);
            case Lost(var failure) -> Optional.of(failure);
        };
    }

    /**
     * It failed.
     *
     * @param bySignal whether somebody else stopped it
     */
    record Failed(JobFailure failure, List<String> errors, boolean bySignal) implements RunEnd {}

    /** Something happened that core doesn't document. Nobody knows what the files are like. */
    record Lost(JobFailure failure) implements RunEnd {}
}
