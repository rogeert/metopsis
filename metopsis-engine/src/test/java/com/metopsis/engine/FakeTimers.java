package com.metopsis.engine;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Timers whose time comes when a test says so, even after they were cancelled, as can happen with real ones. */
final class FakeTimers implements Timers {

    private final List<FakeTimer> all = new CopyOnWriteArrayList<>();

    /** One timer. */
    static final class FakeTimer implements Timer {

        private final Duration delay;
        private final Runnable action;
        private volatile boolean isCancelled;

        private FakeTimer(Duration delay, Runnable action) {
            this.delay = delay;
            this.action = action;
        }

        Duration delay() {
            return delay;
        }

        void fire() {
            action.run();
        }

        boolean isCancelled() {
            return isCancelled;
        }

        @Override
        public void cancel() {
            isCancelled = true;
        }
    }

    @Override
    public Timer after(Duration delay, Runnable action) {
        FakeTimer timer = new FakeTimer(delay, action);
        all.add(timer);
        return timer;
    }

    /** The newest. */
    FakeTimer last() {
        return all.getLast();
    }

    List<FakeTimer> all() {
        return all;
    }

    @Override
    public void close() {
        all.forEach(FakeTimer::cancel);
    }
}
