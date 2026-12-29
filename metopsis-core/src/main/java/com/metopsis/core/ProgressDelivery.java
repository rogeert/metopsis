package com.metopsis.core;

import java.time.Duration;
import java.util.Optional;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Passes progress on to a listener, on a thread of its own. The thread that reads FFmpeg's output never waits for the
 * listener: a slow listener misses older updates, but gets the last one.
 */
final class ProgressDelivery implements OutputReader {

    /** How long a run waits for its listener to take the last update. */
    static final Duration LAST_UPDATE_LIMIT = Duration.ofSeconds(5);

    private static final Logger LOG = LoggerFactory.getLogger(ProgressDelivery.class);

    private final ProgressParser parser;
    private final Consumer<Progress> listener;
    private final Duration lastUpdateLimit;
    private final Runnable whenFirstBlock;
    private final Thread thread;

    // Guarded by this.
    private Progress latest;
    private Progress undelivered;
    private boolean finished;
    private boolean abandoned;

    /** Only changed by the thread that reads the output. */
    private volatile boolean blockSeen;

    /** Only used by the delivery thread. */
    private boolean failureLogged;

    ProgressDelivery(Consumer<Progress> listener) {
        this(listener, Optional.empty(), LAST_UPDATE_LIMIT, () -> {});
    }

    /**
     * @param length how much there will be; empty if unknown
     * @param whenFirstBlock called when FFmpeg reports for the first time, also if it doesn't know the time yet
     */
    ProgressDelivery(
            Consumer<Progress> listener, Optional<Duration> length, Duration lastUpdateLimit, Runnable whenFirstBlock) {
        this.parser = new ProgressParser(length);
        this.whenFirstBlock = whenFirstBlock;
        this.listener = listener;
        this.lastUpdateLimit = lastUpdateLimit;
        this.thread = Thread.ofVirtual().name(WorkerThread.PROGRESS.threadName())
                .start(LogContext.ofThisThread().around(this::deliver));
    }

    synchronized Optional<Progress> latest() {
        return Optional.ofNullable(latest);
    }

    boolean isListenerThread() {
        return Thread.currentThread() == thread;
    }

    @Override
    public void line(String line) {
        if (!blockSeen && ProgressParser.endsBlock(line)) {
            blockSeen = true;
            whenFirstBlock.run();
        }
        parser.accept(line).ifPresent(this::offer);
    }

    @Override
    public boolean hasSeenWork() {
        return blockSeen;
    }

    private synchronized void offer(Progress progress) {
        latest = progress;
        undelivered = progress;
        notifyAll();
    }

    @Override
    public void finish() {
        synchronized (this) {
            finished = true;
            notifyAll();
        }
        try {
            if (!thread.join(lastUpdateLimit)) {
                LOG.warn("The progress listener is still busy after {}; the run ends without it.", lastUpdateLimit);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            abandon();
        }
    }

    /** Makes sure that no call to the listener starts any more. */
    synchronized void abandon() {
        abandoned = true;
    }

    private void deliver() {
        try {
            for (Optional<Progress> next = take(); next.isPresent(); next = take()) {
                call(next.get());
            }
        } catch (InterruptedException e) {
            // Only the listener itself can cause this. The run goes on without it.
            LOG.warn("The progress listener interrupted its own thread and gets no more updates.");
        }
    }

    /** Waits for the next update. Empty when there will be no more. */
    private synchronized Optional<Progress> take() throws InterruptedException {
        while (undelivered == null && !finished) {
            wait();
        }
        Progress next = abandoned ? null : undelivered;
        undelivered = null;
        return Optional.ofNullable(next);
    }

    private void call(Progress progress) {
        try {
            listener.accept(progress);
        } catch (Throwable e) {
            if (!failureLogged) {
                failureLogged = true;
                LOG.warn("The progress listener failed. The run goes on; further failures aren't logged.", e);
            }
        }
    }
}
