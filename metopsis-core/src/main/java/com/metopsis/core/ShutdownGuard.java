package com.metopsis.core;

import java.io.IOException;
import java.time.Duration;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Stops one process when the JVM exits, and waits for what is left to do with its files. Each process has its own guard, so
 * there is no shared list of processes.
 */
final class ShutdownGuard {

    private static final Logger LOG = LoggerFactory.getLogger(ShutdownGuard.class);

    /** Short, so that an exit isn't held up for long. */
    private static final Duration GRACE = Duration.ofSeconds(3);

    private final Thread hook =
            Thread.ofPlatform().name(WorkerThread.SHUTDOWN.threadName()).unstarted(this::stopProcess);

    // Guarded by this.
    private StopSequence stopSequence;
    private boolean shuttingDown;
    private Consumer<Duration> lastStep = limit -> {};

    /**
     * Starts a process under a new guard. The guard is in place before the process exists, so an exit can't slip in
     * between.
     *
     * @throws IllegalStateException if the JVM is already shutting down
     */
    static Guarded start(ProcessBuilder builder) throws IOException {
        ShutdownGuard guard = new ShutdownGuard();
        try {
            Runtime.getRuntime().addShutdownHook(guard.hook);
        } catch (IllegalStateException e) {
            throw refused();
        }
        try {
            return guard.launch(builder);
        } catch (IOException | RuntimeException e) {
            guard.release();
            throw e;
        }
    }

    private synchronized Guarded launch(ProcessBuilder builder) throws IOException {
        if (shuttingDown) {
            // The hook ran between its registration and this call, so it would miss the new process.
            throw refused();
        }
        Process process = builder.start();
        stopSequence = new StopSequence(process, builder.command().getFirst());
        return new Guarded(process, stopSequence, this);
    }

    /** @param lastStep waits this long for what comes after the process, tells it to give up, and never throws */
    synchronized void waitFor(Consumer<Duration> lastStep) {
        this.lastStep = lastStep;
    }

    private static IllegalStateException refused() {
        return new IllegalStateException("The JVM is shutting down, so FFmpeg isn't started any more.");
    }

    /**
     * To be called when the process has ended and nothing is left to do.
     *
     * @return whether the guard was still in place
     */
    boolean release() {
        try {
            return Runtime.getRuntime().removeShutdownHook(hook);
        } catch (IllegalStateException e) {
            // The JVM is shutting down, so the hook is running or done. It finds nothing to stop.
            return false;
        }
    }

    private void stopProcess() {
        StopSequence sequence;
        synchronized (this) {
            shuttingDown = true;
            sequence = stopSequence;
        }
        if (sequence != null) {
            sequence.run(GRACE);
            // A killed process needs a moment. Wait for it, but never hold up the exit for ever.
            if (!sequence.endsWithin(GRACE)) {
                LOG.warn("A process of FFmpeg is still running although the program exits.");
                return;
            }
            Consumer<Duration> afterwards;
            synchronized (this) {
                afterwards = lastStep;
            }
            afterwards.accept(GRACE);
            // Once more: giving up can mean deleting what was made.
            afterwards.accept(GRACE);
        }
    }

    /** A running process and what belongs to it. */
    record Guarded(Process process, StopSequence stopSequence, ShutdownGuard guard) {}
}
