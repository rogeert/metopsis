package com.metopsis.engine;

/** A command that was started. */
interface ActiveRun {

    /** Asks for an early end and returns at once. Does nothing if the run has ended. */
    void stop();

    /** Waits for the end. When this returns or throws, no process of the run is left. */
    RunEnd awaitEnd() throws InterruptedException;
}
