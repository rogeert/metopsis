package com.metopsis.core;

/** Takes what a process writes to stdout. Must return quickly, or the process has to wait. */
interface OutputReader {

    /** Called for each line, always by the same thread. */
    void line(String line);

    /** Whether the process has said that it started its work. Can be asked by any thread. */
    default boolean hasSeenWork() {
        return false;
    }

    /** Called once after the last line. The result of the process is held back until this returns. */
    default void finish() {}
}
