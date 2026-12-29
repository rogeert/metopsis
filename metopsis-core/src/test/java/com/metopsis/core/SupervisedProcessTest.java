package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.metopsis.core.FakeTool.Behaviour;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.MDC;
import org.slf4j.TestMdc;

@Timeout(60)
class SupervisedProcessTest {

    private static final Duration PATIENT = Duration.ofSeconds(30);
    private static final Duration SHORT = Duration.ofMillis(200);

    private final RecordingOutput output = new RecordingOutput();
    private SupervisedProcess process;

    @AfterEach
    void leaveNothingBehind() {
        if (process != null) {
            process.stop(Duration.ZERO);
            process.awaitGone();
        }
    }

    private void start(Behaviour behaviour, String... arguments) {
        process = SupervisedProcess.start(FakeTool.command(behaviour, arguments), output);
    }

    private void startAndAwaitReady(Behaviour behaviour, String... arguments) throws InterruptedException {
        start(behaviour, arguments);
        output.awaitReady();
    }

    /** Not with onExit(), which could wait for another process that got the same ID. */
    private static void awaitEnd(ProcessHandle handle) throws InterruptedException {
        while (handle.isAlive()) {
            Thread.sleep(10);
        }
    }

    private static boolean isAlive(long pid) {
        return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    /** What the threads of a run find in the MDC. */
    private Map<String, String> requestsSeen() throws InterruptedException {
        Map<String, String> seen = new ConcurrentHashMap<>();
        ProgressDelivery delivery = new ProgressDelivery(progress -> seen.put("listener", request()));
        process = SupervisedProcess.start(FakeTool.command(Behaviour.PROGRESS), new OutputReader() {
            @Override
            public void line(String line) {
                seen.put("output", request());
                delivery.line(line);
            }

            @Override
            public void finish() {
                delivery.finish();
            }
        }, (exit, isAbandoned) -> {
            seen.put("end", request());
            return exit;
        });
        return seen;
    }

    private static String request() {
        return String.valueOf(MDC.get("request"));
    }

    /** So that a program can tell which of its FFmpegs a line is from. */
    @Test
    void logsWithTheValuesOfTheThreadThatStartedIt() throws InterruptedException {
        try (TestMdc _ = TestMdc.perThread()) {
            MDC.put("request", "7");
            Map<String, String> seen = requestsSeen();
            MDC.put("request", "8");
            process.await();

            assertThat(seen).containsOnly(Map.entry("output", "7"), Map.entry("listener", "7"), Map.entry("end", "7"));
        }
    }

    @Test
    void takesNoOtherValues() throws InterruptedException {
        try (TestMdc _ = TestMdc.inherited()) {
            LogContext none = LogContext.ofThisThread();
            MDC.put("request", "7");
            AtomicReference<String> seen = new AtomicReference<>();

            Thread.ofPlatform().start(none.around(() -> seen.set(request()))).join();

            assertThat(seen).hasValue("null");
        }
    }

    @Test
    void worksEvenIfTheValuesCantBeRead() throws InterruptedException {
        try (TestMdc _ = TestMdc.broken()) {
            start(Behaviour.PROGRESS);

            assertThat(process.await().isClean()).isTrue();
        }
        assertThat(output.lines()).isNotEmpty();
    }

    @Test
    void reportsASuccess() throws InterruptedException {
        start(Behaviour.EXIT, "0");

        ProcessExit exit = process.await();

        assertThat(exit.isClean()).isTrue();
        assertThat(exit.stopRequested()).isFalse();
        assertThat(exit.errors()).isEmpty();
        assertThat(exit.elapsed()).isPositive();
        assertThat(process.isRunning()).isFalse();
    }

    @Test
    void reportsTheExitCodeOfAFailure() throws InterruptedException {
        start(Behaviour.EXIT, "7");

        ProcessExit exit = process.await();

        assertThat(exit.code()).isEqualTo(7);
        assertThat(exit.isClean()).isFalse();
    }

    @Test
    void treatsAFatalLineAsAFailureEvenWithExitCodeZero() throws InterruptedException {
        start(Behaviour.FATAL_WITH_SUCCESS);

        ProcessExit exit = process.await();

        assertThat(exit.code()).isZero();
        assertThat(exit.isClean()).isFalse();
        assertThat(exit.errors()).containsExactly("File 'a.mp4' already exists.");
    }

    @Test
    void readsEverythingFromBothStreamsBeforeReportingTheEnd() throws InterruptedException {
        start(Behaviour.FLOOD);

        ProcessExit exit = process.await();

        assertThat(output.lines()).hasSize(FakeTool.FLOOD_LINES);
        assertThat(output.isFinished()).isTrue();
        assertThat(exit.errors()).hasSize(50).last().isEqualTo(String.valueOf(FakeTool.FLOOD_LINES - 1));
    }

    @Test
    void waitsForAReaderThatIsSlowerThanTheProcess() throws InterruptedException {
        List<String> handled = new CopyOnWriteArrayList<>();
        process = SupervisedProcess.start(FakeTool.command(Behaviour.ECHO, "a", "b", "c"), new OutputReader() {
            @Override
            public void line(String line) {
                LockSupport.parkNanos(SHORT.toNanos());
                handled.add(line);
            }

            @Override
            public void finish() {
                handled.add("finished");
            }
        });

        process.await();

        assertThat(handled).containsExactly("a", "b", "c", "finished");
    }

    @Test
    void stopsPolitelyWithQ() throws InterruptedException {
        startAndAwaitReady(Behaviour.QUIT_ON_Q);

        process.stop(PATIENT);
        ProcessExit exit = process.await();

        assertThat(exit.isClean()).isTrue();
        assertThat(exit.stopRequested()).isTrue();
        assertThat(exit.elapsed()).isLessThan(PATIENT);
    }

    @Test
    void killsAProcessThatIgnoresTheRequest() throws InterruptedException {
        startAndAwaitReady(Behaviour.IGNORE_Q);

        process.stop(SHORT);
        ProcessExit exit = process.await();

        assertThat(exit.isClean()).isFalse();
        assertThat(exit.stopRequested()).isTrue();
        assertThat(isAlive(process.pid())).isFalse();
    }

    @Test
    void killsTheChildrenToo() throws InterruptedException {
        startAndAwaitReady(Behaviour.IGNORE_Q_WITH_CHILD);
        long child = Long.parseLong(output.lines().getFirst());
        assertThat(isAlive(child)).isTrue();

        process.stop(SHORT);
        process.awaitGone();

        assertThat(isAlive(process.pid())).isFalse();
        assertThat(isAlive(child)).isFalse();
    }

    /** The end of the output is what tells that Windows has let go of the files. */
    @Test
    void isOnlyGoneWhenItsOutputHasBeenRead() throws Exception {
        CompletableFuture<Void> reading = new CompletableFuture<>();
        CompletableFuture<Void> goOn = new CompletableFuture<>();
        process = SupervisedProcess.start(FakeTool.command(Behaviour.IGNORE_Q), line -> {
            reading.complete(null);
            goOn.join();
        });
        reading.get(20, TimeUnit.SECONDS);
        ProcessHandle handle = ProcessHandle.of(process.pid()).orElseThrow();

        process.stop(Duration.ZERO);
        awaitEnd(handle);
        CompletableFuture<Void> gone = CompletableFuture.runAsync(process::awaitGone);

        assertThatExceptionOfType(TimeoutException.class).isThrownBy(() -> gone.get(500, TimeUnit.MILLISECONDS));
        goOn.complete(null);
        gone.get(20, TimeUnit.SECONDS);
    }

    @Test
    void letsGoOfTheOutputFileWhenItIsStopped(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("output.mp4");
        startAndAwaitReady(Behaviour.HOLD_FILE_IN_CHILD, file.toString());

        process.stop(SHORT);
        process.awaitGone();

        // Fails on Windows while a process still has the file open.
        Files.delete(file);
    }

    @Test
    void letsAnImpatientStopOvertakeAPatientOne() throws InterruptedException {
        startAndAwaitReady(Behaviour.IGNORE_Q);

        process.stop(PATIENT);
        process.stop(SHORT);

        assertThat(process.await().elapsed()).isLessThan(PATIENT);
    }

    @Test
    void letsAnImpatientStopKillAChildThatOutlivesItsParent() throws InterruptedException {
        startAndAwaitReady(Behaviour.QUIT_ON_Q_WITH_CHILD);
        long child = Long.parseLong(output.lines().getFirst());
        ProcessHandle parent = ProcessHandle.of(process.pid()).orElseThrow();
        process.stop(PATIENT);
        awaitEnd(parent);
        assertThat(isAlive(child)).isTrue();
        assertThat(process.isRunning()).isTrue();

        process.stop(SHORT);
        ProcessExit exit = process.await();

        assertThat(isAlive(child)).isFalse();
        assertThat(exit.elapsed()).isLessThan(PATIENT);
        assertThat(exit.isClean()).isFalse();
    }

    @Test
    void ignoresAStopAfterTheEnd() throws InterruptedException {
        start(Behaviour.EXIT, "0");
        ProcessExit exit = process.await();

        process.stop(SHORT);

        assertThat(process.await()).isSameAs(exit);
        assertThat(exit.stopRequested()).isFalse();
    }

    /** One of the ways to wait that stop the process before they throw. */
    private interface Waiting {
        void run() throws InterruptedException, TimeoutException;
    }

    /** Whether the process and its child were still alive when the waiting threw. */
    private List<Boolean> aliveWhenThrown(Waiting waiting, boolean interrupt) throws InterruptedException {
        startAndAwaitReady(Behaviour.IGNORE_Q_WITH_CHILD);
        long child = Long.parseLong(output.lines().getFirst());
        AtomicReference<List<Boolean>> alive = new AtomicReference<>();
        Thread thread = Thread.ofPlatform().start(() -> {
            try {
                waiting.run();
            } catch (InterruptedException | TimeoutException e) {
                alive.set(List.of(isAlive(process.pid()), isAlive(child)));
            }
        });
        if (interrupt) {
            thread.interrupt();
        }
        thread.join();
        return alive.get();
    }

    @Test
    void stopsTheProcessBeforePassingOnAnInterrupt() throws InterruptedException {
        assertThat(aliveWhenThrown(() -> process.awaitOrStop(SHORT), true)).containsExactly(false, false);
    }

    @Test
    void stopsTheProcessBeforePassingOnAnInterruptOfALimitedWait() throws InterruptedException {
        assertThat(aliveWhenThrown(() -> process.awaitOrStop(Duration.ofMinutes(1), SHORT), true))
                .containsExactly(false, false);
    }

    @Test
    void stopsTheProcessBeforeReportingThatTheTimeIsUp() throws InterruptedException {
        assertThat(aliveWhenThrown(() -> process.awaitOrStop(Duration.ofMillis(1), SHORT), false))
                .containsExactly(false, false);
    }

    @Test
    void goesOnWhenOneOfTheWaitingThreadsIsInterrupted() throws Exception {
        startAndAwaitReady(Behaviour.QUIT_ON_Q);
        CompletableFuture<ProcessExit> patient = new CompletableFuture<>();
        AtomicBoolean interrupted = new AtomicBoolean();
        Thread.ofPlatform().start(() -> {
            try {
                patient.complete(process.await());
            } catch (InterruptedException e) {
                patient.completeExceptionally(e);
            }
        });
        Thread impatient = Thread.ofPlatform().start(() -> {
            try {
                process.await();
            } catch (InterruptedException e) {
                interrupted.set(true);
            }
        });

        impatient.interrupt();
        impatient.join();

        assertThat(interrupted).isTrue();
        assertThat(process.isRunning()).isTrue();
        assertThat(patient).isNotDone();
        process.stop(PATIENT);
        assertThat(patient.get(20, TimeUnit.SECONDS).isClean()).isTrue();
    }

    @Test
    void turnsLogColoursOff() throws InterruptedException {
        start(Behaviour.NO_COLOUR);
        process.await();

        assertThat(output.lines()).containsExactly("1");
    }

    @Test
    void namesTheProgramThatCannotBeStarted() {
        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(() -> SupervisedProcess.start(List.of("no-such-ffmpeg"), output))
                .withMessageContaining("Could not start no-such-ffmpeg")
                .withMessageContaining("Check that");
    }

    @Test
    void waitsForAChildThatOutlivesALauncherThatEndsByItself() throws InterruptedException {
        startAndAwaitReady(Behaviour.EXIT_WITH_CHILD);
        ProcessHandle launcher = ProcessHandle.of(process.pid()).orElseThrow();
        long child = Long.parseLong(output.lines().getFirst());
        awaitEnd(launcher);
        assertThat(isAlive(child)).isTrue();
        assertThat(process.isRunning()).isTrue();

        process.stop(SHORT);
        ProcessExit exit = process.await();

        assertThat(isAlive(child)).isFalse();
        assertThat(exit.isClean()).isFalse();
        assertThat(exit.stopRequested()).isTrue();
    }

    @Test
    void removesItsShutdownHookAtTheEnd() throws InterruptedException {
        start(Behaviour.EXIT, "0");

        process.await();

        assertThat(process.guard().release()).isFalse();
    }

    @Test
    void readsOnAndReportsAProblemWithALine() {
        AtomicInteger lines = new AtomicInteger();
        process = SupervisedProcess.start(FakeTool.command(Behaviour.FLOOD), line -> {
            if (lines.incrementAndGet() == 1) {
                throw new StackOverflowError("broken line");
            }
        });

        assertThatIllegalStateException().isThrownBy(process::await).havingRootCause().withMessage("broken line");
        assertThat(lines).hasValue(FakeTool.FLOOD_LINES);
    }

    @Test
    void reportsAnErrorAtTheEndInsteadOfWaitingForEver() {
        process = SupervisedProcess.start(FakeTool.command(Behaviour.EXIT, "0"), new OutputReader() {
            @Override
            public void line(String line) {}

            @Override
            public void finish() {
                throw new StackOverflowError("broken end");
            }
        });

        assertThatIllegalStateException().isThrownBy(process::await).havingRootCause().withMessage("broken end");
    }

    @Test
    void reportsAProblemWhileHandlingTheOutput() {
        process = SupervisedProcess.start(FakeTool.command(Behaviour.EXIT, "0"), new OutputReader() {
            @Override
            public void line(String line) {}

            @Override
            public void finish() {
                throw new IllegalArgumentException("broken");
            }
        });

        assertThatIllegalStateException().isThrownBy(process::await).havingRootCause().withMessage("broken");
    }
}
