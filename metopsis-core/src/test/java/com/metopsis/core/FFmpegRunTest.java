package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.metopsis.core.FakeTool.Behaviour;
import com.metopsis.core.RunResult.Ending;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(60)
class FFmpegRunTest {

    /** Too long to count it in nanoseconds. */
    private static final Duration LONGEST = Duration.ofSeconds(Long.MAX_VALUE);

    private static final Consumer<Progress> NOBODY = progress -> {};

    private final StartedProcesses processes = new StartedProcesses();

    private static FFmpegRun start(Behaviour behaviour, String... arguments) {
        return FFmpegRun.start(FakeTool.command(behaviour, arguments), NOBODY);
    }

    @Test
    void completes() throws InterruptedException {
        try (FFmpegRun run = start(Behaviour.PROGRESS)) {
            RunResult result = run.await();

            assertThat(result.ending()).isEqualTo(Ending.COMPLETED);
            assertThat(result.lastProgress().orElseThrow().time()).isEqualTo(Duration.ofSeconds(2));
            assertThat(result.errors()).isEmpty();
            assertThat(run.isRunning()).isFalse();
            assertThat(run.progress()).isEqualTo(result.lastProgress());
            assertThat(run.await()).isEqualTo(result);
        }
    }

    @Test
    void namesItsProcess() {
        try (FFmpegRun run = start(Behaviour.QUIT_ON_Q)) {
            FFmpegProcess process = run.process().orElseThrow();

            assertThat(process.id()).isEqualTo(run.handle().pid());
            assertThat(run.handle().info().startInstant()).contains(process.startedAt());
        }
    }

    @Test
    void keepsTheErrorsOfARunThatCompletes() throws InterruptedException {
        try (FFmpegRun run = start(Behaviour.FLOOD)) {
            RunResult result = run.await();

            assertThat(result.ending()).isEqualTo(Ending.COMPLETED);
            assertThat(result.lastProgress()).isEmpty();
            assertThat(result.errors()).hasSize(50);
        }
    }

    @Test
    void throwsEveryTimeItIsAskedAboutAFailure() {
        try (FFmpegRun run = start(Behaviour.EXIT, "9")) {
            for (int i = 0; i < 2; i++) {
                assertThatExceptionOfType(FFmpegFailedException.class)
                        .isThrownBy(run::await)
                        .withMessageContaining("exit code 9")
                        .satisfies(failure -> assertThat(failure.exitCode()).hasValue(9))
                        .satisfies(failure -> assertThat(failure.commandLine()).endsWith("EXIT", "9"));
            }
        }
    }

    @Test
    void explainsAnOutputThatExists() {
        try (FFmpegRun run = start(Behaviour.FATAL_WITH_SUCCESS)) {
            assertThatExceptionOfType(FFmpegFailedException.class)
                    .isThrownBy(run::await)
                    .withMessage("""
                            FFmpeg refused to replace an existing file: a.mp4
                            Call overwrite() on the command to replace it, or choose another output.""");
        }
    }

    @Test
    void stopsProperly() throws InterruptedException {
        try (FFmpegRun run = start(Behaviour.PROGRESS_THEN_QUIT_ON_Q)) {
            assertThat(run.isRunning()).isTrue();

            run.stop();
            run.stop();

            assertThat(run.await().ending()).isEqualTo(Ending.STOPPED);
        }
    }

    @Test
    void reportsAnAbortedRun() throws InterruptedException {
        try (FFmpegRun run = start(Behaviour.IGNORE_Q)) {
            run.stop(Duration.ofMillis(200));

            assertThat(run.await().ending()).isEqualTo(Ending.ABORTED);
        }
    }

    @Test
    void doesNotTakeAFailureForAStopThatCameLater() throws InterruptedException {
        try (FFmpegRun run = start(Behaviour.EXIT, "9")) {
            while (run.isRunning()) {
                Thread.sleep(5);
            }
            run.stop();

            assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(run::await);
        }
    }

    @Test
    void rejectsANegativeGracePeriod() {
        try (FFmpegRun run = start(Behaviour.EXIT, "0")) {
            assertThatIllegalArgumentException().isThrownBy(() -> run.stop(Duration.ofSeconds(-1)));
        }
    }

    @Test
    void leavesNoProcessWhenClosed() {
        List<ProcessHandle> started;
        try (FFmpegRun run = start(Behaviour.QUIT_ON_Q)) {
            started = processes.now();
            assertThat(run.isRunning()).isTrue();
        }

        assertThat(started).isNotEmpty().noneMatch(ProcessHandle::isAlive);
    }

    @Test
    void closesEvenWhenInterruptedAndKeepsTheInterrupt() {
        FFmpegRun run = start(Behaviour.QUIT_ON_Q);
        Thread.currentThread().interrupt();

        run.close();

        assertThat(Thread.interrupted()).isTrue();
        assertThat(run.isRunning()).isFalse();
    }

    @Test
    void logsAFailureThatNobodyAskedAbout() throws InterruptedException {
        FFmpegRun run = start(Behaviour.EXIT, "9");
        while (run.isRunning()) {
            Thread.sleep(5);
        }

        assertThat(CapturedLog.of(run::close)).contains("closed without asking").contains("exit code 9");
        assertThat(CapturedLog.of(run::close)).isEmpty();
    }

    @Test
    void doesNotLogAFailureThatWasReported() {
        FFmpegRun run = start(Behaviour.EXIT, "9");
        assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(run::await);

        assertThat(CapturedLog.of(run::close)).isEmpty();
    }

    @Test
    void completesWithAListenerThatFails() throws InterruptedException {
        Consumer<Progress> failing = progress -> {
            throw new IllegalStateException("a test failure, not a real one");
        };
        try (FFmpegRun run = FFmpegRun.start(FakeTool.command(Behaviour.PROGRESS), failing)) {
            assertThat(run.await().ending()).isEqualTo(Ending.COMPLETED);
        }
    }

    /** Runs an action with the run itself, inside its listener. */
    private static void insideListener(Consumer<FFmpegRun> action) throws Exception {
        CompletableFuture<FFmpegRun> self = new CompletableFuture<>();
        CompletableFuture<Void> done = new CompletableFuture<>();
        Consumer<Progress> listener = progress -> {
            try {
                action.accept(self.join());
                done.complete(null);
            } catch (Throwable e) {
                done.completeExceptionally(e);
            }
        };
        try (FFmpegRun run =
                FFmpegRun.start(FakeTool.command(Behaviour.PROGRESS_THEN_QUIT_ON_Q), listener)) {
            self.complete(run);
            done.get(30, TimeUnit.SECONDS);
        }
    }

    @Test
    void canBeStoppedByItsListener() throws Exception {
        AtomicReference<FFmpegRun> stopped = new AtomicReference<>();

        insideListener(run -> {
            run.stop();
            stopped.set(run);
        });

        assertThat(stopped.get().await().ending()).isEqualTo(Ending.STOPPED);
    }

    @Test
    void canBeClosedByItsListener() throws Exception {
        insideListener(run -> {
            long start = System.nanoTime();
            run.close();
            assertThat(run.isRunning()).isFalse();
            assertThat(Duration.ofNanos(System.nanoTime() - start))
                    .as("it must not wait for itself")
                    .isLessThan(ProgressDelivery.LAST_UPDATE_LIMIT);
        });
    }

    @Test
    void refusesToLetItsListenerWaitForItself() throws Exception {
        insideListener(run -> assertThatExceptionOfType(IllegalStateException.class)
                .isThrownBy(run::await)
                .withMessageContaining("Call await() outside it"));
    }

    /** Counts its calls, and stays in the first until it may go on. */
    private static final class BusyListener implements Consumer<Progress> {

        private final AtomicInteger calls = new AtomicInteger();
        private final CountDownLatch busy = new CountDownLatch(1);
        private final CompletableFuture<Void> goOn = new CompletableFuture<>();

        @Override
        public void accept(Progress progress) {
            calls.incrementAndGet();
            busy.countDown();
            goOn.join();
        }

        /** Waits until the listener is in its first call and the second update waits for it. */
        private void awaitBusy(FFmpegRun run) throws InterruptedException {
            busy.await();
            while (run.progress().orElseThrow().time().toSeconds() < 2) {
                Thread.sleep(5);
            }
        }
    }

    @Test
    void stopsTheProcessAndTheListenerWhenInterruptedInAwaitOrStop() throws InterruptedException {
        BusyListener listener = new BusyListener();
        AtomicBoolean goneWhenInterrupted = new AtomicBoolean();
        try (FFmpegRun run = FFmpegRun.start(FakeTool.command(Behaviour.PROGRESS_THEN_QUIT_ON_Q), listener)) {
            listener.awaitBusy(run);
            Thread waiting = Thread.ofPlatform().start(() -> {
                try {
                    run.awaitOrStop();
                } catch (InterruptedException e) {
                    goneWhenInterrupted.set(!run.isRunning());
                }
            });

            waiting.interrupt();
            waiting.join();
            listener.goOn.complete(null);
        }

        assertThat(goneWhenInterrupted).isTrue();
        assertThat(listener.calls).hasValue(1);
    }

    @Test
    void waitsForItsListenerWhenClosed() throws Exception {
        BusyListener listener = new BusyListener();
        FFmpegRun run = FFmpegRun.start(FakeTool.command(Behaviour.PROGRESS_THEN_QUIT_ON_Q), listener);
        listener.awaitBusy(run);

        CompletableFuture<Integer> callsWhenClosed = CompletableFuture.supplyAsync(() -> {
            run.close();
            return listener.calls.get();
        });

        assertThatExceptionOfType(TimeoutException.class)
                .isThrownBy(() -> callsWhenClosed.get(1, TimeUnit.SECONDS));
        listener.goOn.complete(null);
        assertThat(callsWhenClosed.get(20, TimeUnit.SECONDS)).isEqualTo(2);
    }

    @Test
    void doesNotLogARunThatWasStoppedOrCompleted() throws InterruptedException {
        FFmpegRun completed = start(Behaviour.EXIT, "0");
        while (completed.isRunning()) {
            Thread.sleep(5);
        }

        assertThat(CapturedLog.of(completed::close)).isEmpty();
        assertThat(CapturedLog.of(start(Behaviour.PROGRESS_THEN_QUIT_ON_Q)::close)).isEmpty();
    }

    /** The listener closes the run, and so asks for the check first; then the waiting thread is told. */
    @Test
    void doesNotLogAFailureThatSomeoneIsWaitingFor() throws InterruptedException {
        CompletableFuture<FFmpegRun> self = new CompletableFuture<>();
        CompletableFuture<Void> goOn = new CompletableFuture<>();
        FFmpegRun run = FFmpegRun.start(FakeTool.command(Behaviour.PROGRESS_AND_FAIL), progress -> {
            goOn.join();
            self.join().close();
        });
        self.complete(run);
        CompletableFuture<Throwable> told = new CompletableFuture<>();
        Thread waiting = Thread.ofPlatform().start(() -> {
            try {
                run.await();
            } catch (Throwable e) {
                told.complete(e);
            }
        });
        while (run.isRunning() || waiting.getState() != Thread.State.WAITING) {
            Thread.sleep(5);
        }

        String log = CapturedLog.of(() -> {
            goOn.complete(null);
            told.join();
        });

        assertThat(log).isEmpty();
        assertThat(told.join()).isInstanceOf(FFmpegFailedException.class);
    }

    @Test
    void doesTheLastStepBeforeAnyoneHearsOfTheEnd() throws InterruptedException {
        AtomicReference<Ending> seen = new AtomicReference<>();
        try (FFmpegRun run = FFmpegRun.start(FakeTool.command(Behaviour.PROGRESS), NOBODY, (ending, isAbandoned) -> {
            LockSupport.parkNanos(Duration.ofMillis(200).toNanos());
            seen.set(ending);
        })) {
            while (run.isRunning()) {
                Thread.sleep(5);
            }
            assertThat(seen).hasValue(Ending.COMPLETED);
        }
    }

    @Test
    void failsIfTheLastStepFails() {
        try (FFmpegRun run = FFmpegRun.start(FakeTool.command(Behaviour.PROGRESS), NOBODY, (ending, isAbandoned) -> {
            throw new FFmpegRun.UnfinishedException("disk full", null);
        })) {
            assertThatExceptionOfType(FFmpegFailedException.class)
                    .isThrownBy(run::await)
                    .withMessageContaining("disk full")
                    .satisfies(failure -> assertThat(failure.exitCode()).isEmpty());
        }
    }

    /** Such as an HLS package that is being encrypted. */
    @Test
    void aStopAlsoEndsTheLastStep() throws InterruptedException {
        CompletableFuture<Void> begun = new CompletableFuture<>();
        try (FFmpegRun run = FFmpegRun.start(
                FakeTool.command(Behaviour.PROGRESS), NOBODY, (ending, isAbandoned) -> {
                    begun.complete(null);
                    while (!isAbandoned.getAsBoolean()) {
                        Thread.onSpinWait();
                    }
                    throw new FFmpegRun.AbandonedException();
                })) {
            begun.join();
            run.stop(Duration.ofMillis(100));
            assertThat(run.await().ending()).isEqualTo(Ending.ABORTED);
        }
    }

    @Test
    void aStopGivesTheLastStepTime() throws InterruptedException {
        CompletableFuture<Void> begun = new CompletableFuture<>();
        AtomicBoolean wasAbandoned = new AtomicBoolean();
        try (FFmpegRun run = FFmpegRun.start(
                FakeTool.command(Behaviour.PROGRESS), NOBODY, (ending, isAbandoned) -> {
                    begun.complete(null);
                    LockSupport.parkNanos(Duration.ofMillis(300).toNanos());
                    wasAbandoned.set(isAbandoned.getAsBoolean());
                })) {
            begun.join();
            run.stop(LONGEST);
            assertThat(run.await().ending()).isEqualTo(Ending.COMPLETED);
        }
        assertThat(wasAbandoned).isFalse();
    }

    @Test
    void leavesOutTheLastStepAfterAFailure() {
        AtomicReference<Ending> seen = new AtomicReference<>();
        AtomicBoolean closed = new AtomicBoolean();
        FFmpegRun.Completion completion = new FFmpegRun.Completion() {
            @Override
            public void run(Ending ending, BooleanSupplier isAbandoned) {
                seen.set(ending);
            }

            @Override
            public void close() {
                closed.set(true);
            }
        };
        try (FFmpegRun run = FFmpegRun.start(FakeTool.command(Behaviour.EXIT, "9"), NOBODY, completion)) {
            assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(run::await);
        }
        assertThat(seen).hasValue(null);
        assertThat(closed).isTrue();
    }

    /** What a clean-up relies on. */
    @Test
    void tellsTheLastStepWhenFFmpegReportsForTheFirstTimeAndThatItFailed() {
        List<String> calls = new CopyOnWriteArrayList<>();
        FFmpegRun.Completion completion = new FFmpegRun.Completion() {
            @Override
            public void outputsAreOpen() {
                calls.add("open");
            }

            @Override
            public void run(Ending ending, BooleanSupplier isAbandoned) {
                calls.add("run");
            }

            @Override
            public void failed() {
                calls.add("failed");
            }

            @Override
            public void close() {
                calls.add("close");
            }
        };

        try (FFmpegRun run = FFmpegRun.start(FakeTool.command(Behaviour.PROGRESS_AND_FAIL), NOBODY, completion)) {
            assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(run::await);
        }
        assertThat(calls).containsExactly("open", "failed", "close");

        calls.clear();
        try (FFmpegRun run = FFmpegRun.start(FakeTool.command(Behaviour.EXIT, "9"), NOBODY, completion)) {
            assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(run::await);
        }
        assertThat(calls).containsExactly("failed", "close");

        // After Ctrl+C, FFmpeg finishes its files and ends with this code.
        calls.clear();
        try (FFmpegRun run = FFmpegRun.start(FakeTool.command(
                Behaviour.LOG_AND_EXIT, "255", "[info] Exiting normally, received signal 2."), NOBODY, completion)) {
            assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(run::await)
                    .matches(FFmpegFailedException::stoppedBySignal);
        }
        assertThat(calls).containsExactly("close");

        // An encoder can fail with the same code.
        calls.clear();
        try (FFmpegRun run = FFmpegRun.start(FakeTool.command(Behaviour.EXIT, "255"), NOBODY, completion)) {
            assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(run::await)
                    .matches(failure -> !failure.stoppedBySignal());
        }
        assertThat(calls).containsExactly("failed", "close");
    }

    @Test
    void hidesSecretsInTheLogAndTheException() {
        String address = "http://me:geheim@host/film.mp4";
        List<String> commandLine = FakeTool.command(Behaviour.PROBE_MISSING_FILE, "-i", address);

        try (FFmpegRun run = FFmpegRun.start(commandLine, NOBODY)) {
            assertThatExceptionOfType(FFmpegFailedException.class)
                    .isThrownBy(run::await)
                    .satisfies(failure -> assertThat(failure.commandLine())
                            .endsWith("-i", "http://***@host/film.mp4"));

            assertThat(run.log().commandLine()).endsWith("-i", "http://***@host/film.mp4");
            assertThat(run.log().lines()).isNotEmpty();
            assertThat(run.log().toString()).contains("http://***@host/film.mp4\n", " ERROR ").doesNotContain("geheim");
        }
    }
}
