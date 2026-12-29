package com.metopsis.core;

import com.metopsis.core.RunResult.Ending;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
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

    /** Why the last step failed; null if it didn't. Set before anyone hears of the end. */
    private final AtomicReference<Exception> completionProblem;

    /** Whether someone was told how the run ended. */
    private final AtomicBoolean outcomeSeen = new AtomicBoolean();

    /** Those who are waiting will be told, even if someone else closes the run first. */
    private final AtomicInteger waiting = new AtomicInteger();

    /** What is left to do when FFmpeg has ended properly, as part of the run. */
    interface Completion extends AutoCloseable {

        /** Called when FFmpeg reports progress for the first time. By then it has opened all outputs. */
        default void outputsAreOpen() {}

        /** Called instead of {@link #run} if FFmpeg failed by itself. */
        default void failed() {}

        /**
         * @param ending either {@link Ending#COMPLETED} or {@link Ending#STOPPED}
         * @param isAbandoned whether a stop has waited long enough. Something slow must ask again and again
         * @throws AbandonedException if it gave up because of that
         */
        void run(Ending ending, BooleanSupplier isAbandoned) throws UnfinishedException, AbandonedException;

        /** Called after every ending, also after a failure. Must not throw. */
        @Override
        default void close() {}
    }

    /** Why the last step couldn't be done and what to do, for people. */
    static final class UnfinishedException extends Exception {

        private static final long serialVersionUID = 1L;

        UnfinishedException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** The last step gave up, because a stop had waited long enough. */
    static final class AbandonedException extends Exception {

        private static final long serialVersionUID = 1L;
    }

    private FFmpegRun(
            List<String> commandLine, ProgressDelivery delivery, SupervisedProcess process,
            AtomicReference<Exception> completionProblem) {
        this.commandLine = commandLine;
        this.delivery = delivery;
        this.process = process;
        this.completionProblem = completionProblem;
    }

    static FFmpegRun start(List<String> commandLine, Consumer<Progress> listener) {
        return start(commandLine, listener, (ending, isAbandoned) -> {});
    }

    static FFmpegRun start(List<String> commandLine, Consumer<Progress> listener, Completion completion) {
        return start(commandLine, listener, Optional.empty(), completion);
    }

    /** @param length how much there will be, for the progress; empty if unknown */
    static FFmpegRun start(
            List<String> commandLine, Consumer<Progress> listener, Optional<Duration> length, Completion completion) {
        ProgressDelivery delivery = new ProgressDelivery(
                listener, length, ProgressDelivery.LAST_UPDATE_LIMIT, completion::outputsAreOpen);
        try {
            AtomicReference<Exception> problem = new AtomicReference<>();
            SupervisedProcess process = SupervisedProcess.start(
                    commandLine, delivery, (exit, isAbandoned) -> complete(completion, exit, isAbandoned, problem));
            return new FFmpegRun(commandLine, delivery, process, problem);
        } catch (RuntimeException e) {
            delivery.finish();
            throw e;
        }
    }

    /** @param problem set if there is one */
    private static ProcessExit complete(
            Completion completion, ProcessExit exit, BooleanSupplier isAbandoned, AtomicReference<Exception> problem) {
        try (completion) {
            if (failed(exit)) {
                if (!exit.isAfterSignal()) {
                    completion.failed();
                }
            } else if (ending(exit) != Ending.ABORTED) {
                completion.run(ending(exit), isAbandoned);
            }
        } catch (AbandonedException e) {
            return exit.abandoned();
        } catch (UnfinishedException | RuntimeException e) {
            problem.set(e);
        }
        return exit;
    }

    /** For looking only. */
    ProcessHandle handle() {
        return process.handle();
    }

    /** Which process FFmpeg is; empty if the system doesn't tell when it was started, or if it has ended. */
    public Optional<FFmpegProcess> process() {
        ProcessHandle handle = process.handle();
        return handle.info().startInstant().map(start -> new FFmpegProcess(handle.pid(), start));
    }

    /** Whether FFmpeg is still running. */
    public boolean isRunning() {
        return process.isRunning();
    }

    /** The latest progress; empty until FFmpeg reports the first. */
    public Optional<Progress> progress() {
        return delivery.latest();
    }

    /** What FFmpeg has written so far. It is complete when the run has ended. */
    public RunLog log() {
        return new RunLog(Secrets.hideInCommandLine(commandLine), process.log());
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
     * killed. An HLS package that is being encrypted then gets as long to be finished; otherwise it is deleted. Does
     * nothing if the run has ended.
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
        failure(exit).ifPresent(failure -> {
            throw failure;
        });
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

    private Optional<FFmpegFailedException> failure(ProcessExit exit) {
        if (failed(exit)) {
            String message =
                    FailureAdvice.message("FFmpeg failed with exit code " + exit.code() + ".", exit.errors());
            OptionalInt code = OptionalInt.of(exit.code());
            return Optional.of(exit.isAfterSignal()
                    ? FFmpegFailedException.afterSignal(message, code, exit.errors(), commandLine)
                    : new FFmpegFailedException(message, code, exit.errors(), commandLine));
        }
        return Optional.ofNullable(completionProblem.get()).map(problem -> new FFmpegFailedException(
                problem instanceof UnfinishedException ? problem.getMessage() : "The last step failed: " + problem,
                OptionalInt.empty(),
                exit.errors(),
                commandLine,
                problem));
    }

    private void logUnseenFailure(ProcessExit exit) {
        Optional<FFmpegFailedException> failure = failure(exit);
        if (failure.isPresent() && waiting.get() == 0 && outcomeSeen.compareAndSet(false, true)) {
            LOG.warn("A run failed, and was closed without asking for its result.", failure.get());
        }
    }
}
