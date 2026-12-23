package com.metopsis.engine;

import com.metopsis.core.FFmpegProcess;
import java.util.Optional;

/** A command that was started. */
interface ActiveRun {

    /** Asks for an early end and returns at once. Does nothing if the run has ended. */
    void stop();

    /** Which process it is; empty if that can't be told. */
    Optional<FFmpegProcess> process();

    /** Waits for the end. When this returns or throws, no process of the run is left. */
    RunEnd awaitEnd() throws InterruptedException;
}
