package com.metopsis.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A running FFmpeg or ffprobe. Always reads both of its output streams, so it can never get stuck on a full pipe, and
 * makes sure that no process is left behind.
 */
final class SupervisedProcess {

    private static final Logger LOG = LoggerFactory.getLogger(SupervisedProcess.class);

    /** How long to keep reading after the process has ended. Only a stray child can keep a stream open longer. */
    private static final Duration DRAIN_LIMIT = Duration.ofSeconds(5);

    /** Keeps colour codes out of the log, even if the user's environment asks for them. */
    private static final String NO_COLOUR_VARIABLE = "AV_LOG_FORCE_NOCOLOR";

    private static final String ENABLED = "1";

    /** Of the thread that started this. */
    private final LogContext logContext = LogContext.ofThisThread();

    private final Process process;
    private final StopSequence stopSequence;
    private final ShutdownGuard guard;
    private final OutputReader output;
    private final LogCollector log;
    private final long startNanos = System.nanoTime();
    private final Thread outputThread;
    private final Thread logThread;

    /** The first problem while handling what the process wrote. */
    private final AtomicReference<Throwable> readingProblem = new AtomicReference<>();

    private final LastStep lastStep;

    /** Whether the last step took longer than a stop allows. */
    private volatile boolean abandoned;

    private volatile boolean readingOver;

    /** Done when no process is left. */
    private final CompletableFuture<Void> gone = new CompletableFuture<>();

    /** Done when, in addition, everything the process wrote has been handled. */
    private final CompletableFuture<ProcessExit> exit = new CompletableFuture<>();

    /** What is left to do once the process has ended and before anyone is told. */
    @FunctionalInterface
    interface LastStep {

        /**
         * Must not throw.
         *
         * @param isAbandoned whether to give up, to be asked again and again
         * @return the end that everyone is told
         */
        ProcessExit run(ProcessExit exit, BooleanSupplier isAbandoned);
    }

    private SupervisedProcess(
            ShutdownGuard.Guarded guarded, Secrets secrets, OutputReader output, LastStep lastStep) {
        this.log = new LogCollector(secrets);
        this.process = guarded.process();
        this.stopSequence = guarded.stopSequence();
        this.guard = guarded.guard();
        this.output = output;
        this.lastStep = lastStep;
        this.outputThread = reader(WorkerThread.OUTPUT, process.getInputStream(), output::line);
        this.logThread = reader(WorkerThread.LOG, process.getErrorStream(), log::line);
        guard.waitFor(this::limitLastStep);
    }

    /**
     * Starts a process.
     *
     * @param commandLine the executable and its arguments
     * @throws FFmpegUnavailableException if the executable can't be started
     * @throws IllegalArgumentException if the system can't pass on one of the arguments
     * @throws IllegalStateException if the JVM is shutting down
     */
    static SupervisedProcess start(List<String> commandLine, OutputReader output) {
        return start(commandLine, output, (ended, isAbandoned) -> ended);
    }

    /**
     * Starts a process, as {@link #start(List, OutputReader)} does.
     *
     * @param lastStep called once the process has ended, before anyone is told
     */
    static SupervisedProcess start(List<String> commandLine, OutputReader output, LastStep lastStep) {
        ProcessBuilder builder = new ProcessBuilder(WindowsArguments.prepare(UnixArguments.check(commandLine)));
        builder.environment().put(NO_COLOUR_VARIABLE, ENABLED);
        SupervisedProcess supervised;
        try {
            supervised = new SupervisedProcess(ShutdownGuard.start(builder), Secrets.of(commandLine), output, lastStep);
        } catch (IOException e) {
            throw new FFmpegUnavailableException("Could not start " + commandLine.getFirst()
                    + ". Check that it is a working FFmpeg program and that you may run it. Reason: "
                    + e.getMessage(), e);
        }
        supervised.outputThread.start();
        supervised.logThread.start();
        // Not Process.waitFor: on Windows, that would block the thread beneath a virtual thread.
        supervised.process.onExit().thenRun(() -> Thread.ofVirtual()
                .name(WorkerThread.EXIT.threadName())
                .start(supervised.logContext.around(supervised::complete)));
        LOG.debug("Started process {}: {}", supervised.process.pid(), Secrets.hideInCommandLine(commandLine));
        return supervised;
    }

    long pid() {
        return process.pid();
    }

    /** For looking only: stopping goes through {@link #stop(Duration)}. */
    ProcessHandle handle() {
        return process.toHandle();
    }

    /** What it has logged so far. */
    List<LogLine> log() {
        return log.lines();
    }

    boolean isRunning() {
        return !gone.isDone();
    }

    /** Waits for the end. An interrupt ends only the waiting. */
    ProcessExit await() throws InterruptedException {
        try {
            return exit.get();
        } catch (ExecutionException e) {
            throw lostTrack(e);
        }
    }

    /** Waits for the end. An interrupt stops the process, and is passed on when no process is left. */
    ProcessExit awaitOrStop(Duration grace) throws InterruptedException {
        try {
            return await();
        } catch (InterruptedException e) {
            stop(grace);
            awaitGone();
            throw e;
        }
    }

    /**
     * Like {@link #awaitOrStop(Duration)}, but also stops the process after a time limit.
     *
     * @throws TimeoutException if the limit was reached, once no process is left
     */
    ProcessExit awaitOrStop(Duration limit, Duration grace) throws InterruptedException, TimeoutException {
        try {
            return exit.get(TimeUnit.NANOSECONDS.convert(limit), TimeUnit.NANOSECONDS);
        } catch (InterruptedException | TimeoutException e) {
            stop(grace);
            awaitGone();
            throw e;
        } catch (ExecutionException e) {
            throw lostTrack(e);
        }
    }

    /**
     * Asks for a stop and returns at once.
     *
     * @param grace how long to wait after each step of the stop, and then for the last step
     */
    void stop(Duration grace) {
        Thread.ofVirtual().name(WorkerThread.STOP.threadName()).start(logContext.around(() -> {
            stopSequence.run(grace);
            limitLastStep(grace);
        }));
    }

    /** Waits for the last step, and tells it to give up when the time is over. */
    private void limitLastStep(Duration limit) {
        if (!isGoneWithin(limit)) {
            abandoned = true;
        }
    }

    private boolean isGoneWithin(Duration limit) {
        try {
            gone.get(TimeUnit.NANOSECONDS.convert(limit), TimeUnit.NANOSECONDS);
            return true;
        } catch (TimeoutException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException e) {
            throw new IllegalStateException("This is only ever completed.", e);
        }
    }

    /** Waits until no process is left, even if interrupted. */
    void awaitGone() {
        gone.join();
    }

    /** Waits until everything is handled, even if interrupted. Never throws. */
    void awaitEnd() {
        exit.handle((ended, problem) -> null).join();
    }

    /** Calls the action once everything is handled; at once if it already is. */
    void whenEnded(Consumer<ProcessExit> action) {
        exit.thenAccept(action);
    }

    private IllegalStateException lostTrack(ExecutionException e) {
        return new IllegalStateException(
                "Could not handle the output or the end of process " + process.pid(), e.getCause());
    }

    private void complete() {
        Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);
        try {
            // A launcher can end before the FFmpeg that it started.
            stopSequence.awaitDescendants();
            finishReading();
            // Windows says that a process has ended some milliseconds before it lets go of its files. The end of its
            // output comes after that. Before finish(), because the listener it waits for may be closing the run.
            ProcessExit ended = lastStep.run(
                    new ProcessExit(
                            process.exitValue(),
                            stopSequence.wasRequested(),
                            stopSequence.wasForced(),
                            log.hasFatal() && !output.hasSeenWork(),
                            log.hasSignal(),
                            log.errors(),
                            elapsed),
                    () -> abandoned);
            // Not before the last step: an exit of the program must wait for that too.
            guard.release();
            gone.complete(null);
            output.finish();
            if (readingProblem.get() != null) {
                throw readingProblem.get();
            }
            exit.complete(ended);
            // Last, because a logger can hang or fail.
            LOG.debug("Process {} ended with exit code {} after {}.", process.pid(), ended.code(), elapsed);
        } catch (Throwable e) {
            // Also for an Error: whoever waits must not wait for ever.
            guard.release();
            gone.complete(null);
            exit.completeExceptionally(e);
        }
    }

    private void finishReading() throws InterruptedException {
        for (Thread reader : List.of(outputThread, logThread)) {
            if (!reader.join(DRAIN_LIMIT)) {
                LOG.warn("Process {} has ended, but {} is still waiting for its output; ignoring the rest.",
                        process.pid(), reader.getName());
            }
        }
        readingOver = true;
    }

    private Thread reader(WorkerThread name, InputStream stream, Consumer<String> lines) {
        // Not a virtual thread: reading from a process blocks the thread beneath it.
        return Thread.ofPlatform().daemon().name(name.threadName()).unstarted(logContext.around(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line = reader.readLine();
                // By now a launcher has started the real FFmpeg.
                findDescendants();
                for (; line != null; line = reader.readLine()) {
                    handle(line, lines);
                }
            } catch (IOException e) {
                LOG.debug("{} ended early.", name.threadName(), e);
            }
        }));
    }

    /** Never throws, for the same reason as {@link #handle}. */
    private void findDescendants() {
        try {
            stopSequence.findDescendants();
        } catch (RuntimeException e) {
            LOG.warn("Could not look up what process {} has started.", process.pid(), e);
        }
    }

    /** Never throws: the process would get stuck if nobody read on. */
    private void handle(String line, Consumer<String> lines) {
        if (readingOver) {
            return;
        }
        try {
            lines.accept(line);
        } catch (Throwable e) {
            readingProblem.compareAndSet(null, e);
        }
    }

    /** For tests. */
    ShutdownGuard guard() {
        return guard;
    }
}
