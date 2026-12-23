package com.metopsis.core;

import com.metopsis.core.RunResult.Ending;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A command that runs in the background. Use it in try-with-resources: then no FFmpeg is left when the block ends.
 *
 * <p>All methods can be called from any thread. A run doesn't keep the program alive: if the program exits, the run is
 * stopped.
 */
public final class FFmpegRun implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(FFmpegRun.class);

    /** Enough for FFmpeg to finish a normal MP4. */
    private static final Duration STOP_GRACE = Duration.ofSeconds(10);

    /** Shorter, because someone is waiting for the interrupt to take effect. */
    private static final Duration INTERRUPT_GRACE = Duration.ofSeconds(3);

    private final List<String> commandLine;
    private final ProgressDelivery delivery;
    private final SupervisedProcess process;

    /** Whether someone was told how the run ended. */
    private final AtomicBoolean outcomeSeen = new AtomicBoolean();

    /** Those who are waiting will be told, even if someone else closes the run first. */
    private final AtomicInteger waiting = new AtomicInteger();

    private FFmpegRun(List<String> commandLine, ProgressDelivery delivery, SupervisedProcess process) {
        this.commandLine = commandLine;
        this.delivery = delivery;
        this.process = process;
    }

    static FFmpegRun start(List<String> commandLine, Consumer<Progress> listener) {
        ProgressDelivery delivery = new ProgressDelivery(listener);
        try {
            return new FFmpegRun(commandLine, delivery, SupervisedProcess.start(commandLine, delivery));
        } catch (RuntimeException e) {
            delivery.finish();
            throw e;
        }
    }

    /** Whether FFmpeg is still running. */
    public boolean isRunning() {
        return process.isRunning();
    }

    /** The latest progress; empty until FFmpeg reports the first. */
    public Optional<Progress> progress() {
        return delivery.latest();
    }

    /**
     * Waits for the end. Can be called any number of times. An interrupt only ends the waiting; the run goes on.
     *
     * @throws FFmpegFailedException if the run failed by itself, not because it was stopped
     * @throws IllegalStateException if called from the progress listener, which would wait for itself
     */
    public RunResult await() throws InterruptedException {
        if (delivery.isListenerThread()) {
            throw new IllegalStateException("A progress listener can't wait for its own run. Call await() outside it.");
        }
        waiting.incrementAndGet();
        try {
            return outcome(process.await());
        } finally {
            waiting.decrementAndGet();
        }
    }

    /** Like {@link #await()}, but an interrupt stops the run first. */
    RunResult awaitOrStop() throws InterruptedException {
        waiting.incrementAndGet();
        try {
            return outcome(process.awaitOrStop(INTERRUPT_GRACE));
        } catch (InterruptedException e) {
            delivery.abandon();
            throw e;
        } finally {
            waiting.decrementAndGet();
        }
    }

    /**
     * Asks FFmpeg to finish early, and returns at once. If it hasn't ended after 10 seconds, it is terminated or
     * killed. Does nothing if the run has ended.
     */
    public void stop() {
        stop(STOP_GRACE);
    }

    /**
     * Asks FFmpeg to finish early, and returns at once. Does nothing if the run has ended.
     *
     * @param grace how long FFmpeg gets to finish its files before it is terminated or killed
     */
    public void stop(Duration grace) {
        if (grace.isNegative()) {
            throw new IllegalArgumentException("The grace period must not be negative, but is " + grace + ".");
        }
        process.stop(grace);
    }

    /**
     * Stops the run if it is still going, and returns when no process of it is left. If the run had failed and nobody
     * asked for its result, the failure is logged.
     */
    @Override
    public void close() {
        process.stop(STOP_GRACE);
        process.awaitGone();
        if (!delivery.isListenerThread()) {
            process.awaitEnd();
        }
        // At once, except in the listener: there it comes when the listener is done.
        process.whenEnded(this::logUnseenFailure);
    }

    private RunResult outcome(ProcessExit exit) {
        outcomeSeen.set(true);
        if (failed(exit)) {
            throw failure(exit);
        }
        return new RunResult(ending(exit), exit.elapsed(), delivery.latest(), exit.errors());
    }

    private static boolean failed(ProcessExit exit) {
        return !exit.stopRequested() && !exit.isClean();
    }

    private static Ending ending(ProcessExit exit) {
        if (!exit.stopRequested()) {
            return Ending.COMPLETED;
        }
        return exit.isClean() ? Ending.STOPPED : Ending.ABORTED;
    }

    private FFmpegFailedException failure(ProcessExit exit) {
        return new FFmpegFailedException(
                FailureAdvice.message("FFmpeg failed with exit code " + exit.code() + ".", exit.errors()),
                OptionalInt.of(exit.code()),
                exit.errors(),
                commandLine);
    }

    private void logUnseenFailure(ProcessExit exit) {
        if (failed(exit) && waiting.get() == 0 && outcomeSeen.compareAndSet(false, true)) {
            LOG.warn("A run failed, and was closed without asking for its result.", failure(exit));
        }
    }
}
