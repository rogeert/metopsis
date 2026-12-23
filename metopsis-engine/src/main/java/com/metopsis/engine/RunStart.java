package com.metopsis.engine;

/** What came of starting a command. */
sealed interface RunStart {

    /** It runs. */
    record Started(ActiveRun run) implements RunStart {}

    /** It could not be started. */
    record NotStarted(JobFailure failure) implements RunStart {}

    /** The program is exiting, so nothing is started any more. */
    record Exiting() implements RunStart {}
}
