package com.metopsis.engine;

import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.FFmpegProcess;
import com.metopsis.core.FFmpegTask;
import com.metopsis.core.LogLine;
import com.metopsis.core.Progress;
import com.metopsis.core.RunLog;
import com.metopsis.core.RunResult;
import com.metopsis.core.RunResult.Ending;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.MDC;

/** Runs tasks without any process. A run ends when a test says so, or when it is stopped, as with core. */
final class FakeRunner implements Runner {

    static final FFmpegProcess PROCESS = new FFmpegProcess(4711, Instant.EPOCH);

    static final JobFailure FAILURE = new JobFailure("FFmpeg failed.\nTry something else.", OptionalInt.of(1));

    private static final Duration LONGEST_WAIT = Duration.ofSeconds(20);

    static JobFailure failure(String message) {
        return new JobFailure(message, OptionalInt.empty());
    }

    private final Function<FFmpegTask, Optional<RunStart>> refusal;
    private final BlockingQueue<FakeRun> started = new LinkedBlockingQueue<>();
    private final Queue<FakeRun> all = new ConcurrentLinkedQueue<>();
    private final List<FFmpegTask> tasks = new CopyOnWriteArrayList<>();
    private final List<Map<String, String>> logContexts = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean isExiting;
    private volatile boolean startedInterrupted;
    private final AtomicInteger running = new AtomicInteger();
    private final AtomicInteger mostRunning = new AtomicInteger();

    /** Every start succeeds. */
    FakeRunner() {
        this(task -> Optional.empty());
    }

    /** Some starts end differently. */
    FakeRunner(Function<FFmpegTask, Optional<RunStart>> refusal) {
        this.refusal = refusal;
    }

    /** An engine that runs its jobs here. */
    JobEngine engine(EngineSettings settings) {
        return engine(settings, new ThreadTimers());
    }

    JobEngine engine(EngineSettings settings, Timers timers) {
        return new JobEngine(this, timers, settings, ListenerLimits.DEFAULTS);
    }

    static FFmpegCommand command(String name) {
        return FFmpegCommand.raw("-i", name + ".mkv", name + ".mp4");
    }

    /** A start takes a moment, on a thread of its own. */
    static void awaitRunning(Job job) throws InterruptedException {
        await(() -> job.snapshot().state() == JobState.RUNNING, () -> job + " doesn't run: " + job.snapshot());
    }

    private static void await(BooleanSupplier condition, Supplier<String> problem) throws InterruptedException {
        long end = System.nanoTime() + LONGEST_WAIT.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > end) {
                throw new IllegalStateException(problem.get());
            }
            Thread.sleep(1);
        }
    }

    static Progress progress(int seconds) {
        return new Progress(
                Duration.ofSeconds(seconds),
                OptionalLong.empty(),
                OptionalDouble.empty(),
                OptionalDouble.empty(),
                OptionalLong.empty(),
                Optional.empty());
    }

    @Override
    public RunStart start(FFmpegTask task, Consumer<Progress> progress) {
        tasks.add(task);
        ThrownProblem.logSafely(() -> logContexts.add(MDC.getCopyOfContextMap()));
        startedInterrupted |= Thread.currentThread().isInterrupted();
        return refusal.apply(task).orElseGet(() -> {
            mostRunning.accumulateAndGet(running.incrementAndGet(), Math::max);
            FakeRun run = new FakeRun(task, progress);
            all.add(run);
            started.add(run);
            return new RunStart.Started(run);
        });
    }

    @Override
    public boolean isExiting() {
        return isExiting;
    }

    /** Whether a start could have been cut short by an interrupt. */
    boolean startedInterrupted() {
        return startedInterrupted;
    }

    void beginExit() {
        isExiting = true;
    }

    /** The run that was started next, once the engine knows of it. */
    FakeRun next() throws InterruptedException {
        FakeRun run = started.poll(LONGEST_WAIT.toSeconds(), TimeUnit.SECONDS);
        if (run == null) {
            throw new IllegalStateException("No other run was started.");
        }
        run.awaitTaken();
        return run;
    }

    /** The run of the {@link #command} with this name. Jobs that have their turn together start in any order. */
    FakeRun next(String name) throws InterruptedException {
        FFmpegCommand wanted = command(name);
        await(() -> started.stream().anyMatch(run -> run.task.equals(wanted)), () -> name + " was not started.");
        FakeRun run = started.stream().filter(each -> each.task.equals(wanted)).findFirst().orElseThrow();
        started.remove(run);
        run.awaitTaken();
        return run;
    }

    /** Ends every run, so that a test that failed halfway doesn't wait for one for ever. */
    void endAll() {
        all.forEach(run -> run.end(Ending.STOPPED));
    }

    boolean hasStartedMore() {
        return !started.isEmpty();
    }

    List<FFmpegTask> tasks() {
        return tasks;
    }

    /** The MDC at each start, and where each run is awaited. */
    List<Map<String, String>> logContexts() {
        return logContexts;
    }

    int running() {
        return running.get();
    }

    int mostRunning() {
        return mostRunning.get();
    }

    /** One run. Only its first end counts. */
    final class FakeRun implements ActiveRun {

        private final FFmpegTask task;
        private final Consumer<Progress> progress;
        private final CountDownLatch taken = new CountDownLatch(1);
        private final CompletableFuture<RunEnd> end = new CompletableFuture<>();
        private final AtomicInteger stops = new AtomicInteger();
        private final List<LogLine> lines = new CopyOnWriteArrayList<>();
        private volatile boolean endsWhenStopped = true;

        private FakeRun(FFmpegTask task, Consumer<Progress> progress) {
            this.task = task;
            this.progress = progress;
        }

        private void awaitTaken() throws InterruptedException {
            if (!taken.await(LONGEST_WAIT.toSeconds(), TimeUnit.SECONDS)) {
                throw new IllegalStateException("The engine doesn't wait for this run.");
            }
        }

        @Override
        public Optional<FFmpegProcess> process() {
            return Optional.of(PROCESS);
        }

        @Override
        public RunLog log() {
            return new RunLog(List.of("ffmpeg"), lines);
        }

        void write(String text) {
            lines.add(new LogLine(lines.size() + 1L, Instant.EPOCH, LogLine.Level.INFO, text));
        }

        void report(int seconds) {
            progress.accept(progress(seconds));
        }

        void complete() {
            end(Ending.COMPLETED);
        }

        void end(Ending ending, String... errors) {
            end.complete(new RunEnd.Ended(
                    new RunResult(ending, Duration.ofSeconds(1), Optional.of(progress(9)), List.of(errors))));
        }

        void fail() {
            fail(FAILURE);
        }

        void fail(JobFailure failure) {
            end.complete(new RunEnd.Failed(failure, List.of("an error"), false));
        }

        void failBySignal() {
            end.complete(new RunEnd.Failed(FAILURE, List.of("an error"), true));
        }

        void breakDown(Throwable problem) {
            end.completeExceptionally(problem);
        }

        /** From now on, a stop is only counted, so that a test can decide how the run ends. */
        FakeRun keepGoingWhenStopped() {
            endsWhenStopped = false;
            return this;
        }

        int stops() {
            return stops.get();
        }

        @Override
        public void stop() {
            stops.incrementAndGet();
            if (endsWhenStopped) {
                end(Ending.STOPPED);
            }
        }

        @Override
        public RunEnd awaitEnd() throws InterruptedException {
            taken.countDown();
            ThrownProblem.logSafely(() -> logContexts.add(MDC.getCopyOfContextMap()));
            try {
                return end.get();
            } catch (ExecutionException e) {
                throw new IllegalStateException("a test problem, not a real one", e.getCause());
            } finally {
                running.decrementAndGet();
            }
        }
    }
}
