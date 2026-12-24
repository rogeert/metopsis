package com.metopsis.engine;

import com.metopsis.core.RunResult;
import java.util.List;

/** How a run ended. */
sealed interface RunEnd {

    /** It completed or was stopped. */
    record Ended(RunResult result) implements RunEnd {}

    /** It failed by itself. */
    record Failed(JobFailure failure, List<String> errors) implements RunEnd {}

    /** Something happened that core doesn't document. Nobody knows what the files are like. */
    record Lost(JobFailure failure) implements RunEnd {}
}
