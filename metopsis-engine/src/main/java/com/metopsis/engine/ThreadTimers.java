package com.metopsis.engine;

import java.time.Duration;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One virtual thread for all timers of an engine, made for the first of them. It doesn't keep the program running. */
final class ThreadTimers implements Timers {

    private static final String THREAD_NAME = "metopsis-timer";

    private final ScheduledThreadPoolExecutor thread =
            new ScheduledThreadPoolExecutor(1, Thread.ofVirtual().name(THREAD_NAME).factory());

    ThreadTimers() {
        thread.setRemoveOnCancelPolicy(true);
    }

    @Override
    public Timer after(Duration delay, Runnable action) {
        // This conversion takes also a duration that is too long for a long.
        Future<?> scheduled =
                thread.schedule(action, TimeUnit.NANOSECONDS.convert(delay), TimeUnit.NANOSECONDS);
        // Without an interrupt, which could hit a start or a stop of FFmpeg.
        return () -> scheduled.cancel(false);
    }

    @Override
    public void close() {
        thread.shutdownNow();
    }
}
