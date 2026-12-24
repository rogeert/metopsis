package com.metopsis.engine;

import java.time.Duration;

/** Calls something later. An interface, so that tests can let the time come by hand. */
interface Timers extends AutoCloseable {

    /** Something that will be called. */
    interface Timer {

        /** Afterwards it isn't called, unless that has already begun. */
        void cancel();
    }

    /** @param action must be quick and must not throw */
    Timer after(Duration delay, Runnable action);

    /** Forgets everything that hasn't been called. */
    @Override
    void close();
}
