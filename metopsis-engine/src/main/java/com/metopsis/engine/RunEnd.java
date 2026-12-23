package com.metopsis.engine;

import com.metopsis.core.RunResult;
import java.util.List;

/** How a run ended. */
sealed interface RunEnd {

    /** It completed or was stopped. */
    record Ended(RunResult result) implements RunEnd {}

    /** It failed by itself. */
    record Failed(JobFailure failure, List<String> errors) implements RunEnd {}
}
