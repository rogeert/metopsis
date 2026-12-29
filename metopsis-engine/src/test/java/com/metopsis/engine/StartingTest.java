package com.metopsis.engine;

import static com.metopsis.engine.FakeRunner.awaitRunning;
import static com.metopsis.engine.FakeRunner.command;
import static com.metopsis.engine.FakeRunner.progress;
import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.FFmpegTask;
import com.metopsis.core.Progress;
import com.metopsis.engine.FakeRunner.FakeRun;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** What happens while FFmpeg is being started, which can take long, for example in a network folder. */
@Timeout(60)
class StartingTest {

    private static final String SLOW = "slow";

    private final CountDownLatch begun = new CountDownLatch(1);
    private final CompletableFuture<Optional<RunStart>> result = new CompletableFuture<>();
    private final FakeRunner runner = new FakeRunner(task -> {
        if (!task.arguments().contains(SLOW + ".mkv")) {
            return Optional.empty();
        }
        begun.countDown();
        return result.join();
    });
    private final JobEngine engine = runner.engine(EngineSettings.defaults());
    private final List<JobState> states = new CopyOnWriteArrayList<>();

    @AfterEach
    void close() {
        result.complete(Optional.empty());
        runner.endAll();
        engine.close();
    }

    private Job submitSlow() throws InterruptedException {
        engine.addListener(job -> states.add(job.state()));
        Job job = engine.submit(JobRequest.of(SLOW, command(SLOW)).withRetries(1, Duration.ZERO));
        begun.await();
        return job;
    }

    @Test
    void doesNotHoldUpOthers() throws InterruptedException {
        Job slow = submitSlow();

        Job other = engine.submit("other", command("other"));
        Job third = engine.submit("third", command("third"));
        runner.next();
        awaitRunning(other);

        assertThat(slow.snapshot().state()).isEqualTo(JobState.QUEUED);
        assertThat(slow.await(Duration.ZERO)).isEmpty();
        assertThat(third.snapshot().state()).as("the slow one has its turn").isEqualTo(JobState.QUEUED);
        result.complete(Optional.empty());
        awaitRunning(slow);
    }

    @Test
    void aStopReachesTheRunOnceItIsThere() throws InterruptedException {
        Job slow = submitSlow();

        slow.stop();
        assertThat(slow.snapshot().state()).isEqualTo(JobState.QUEUED);
        result.complete(Optional.empty());

        assertThat(slow.await().state()).isEqualTo(JobState.STOPPED);
        assertThat(slow.await().stopReason()).contains(StopReason.REQUESTED);
        engine.close();
        assertThat(states)
                .containsExactly(JobState.QUEUED, JobState.RUNNING, JobState.STOPPING, JobState.STOPPED);
    }

    @Test
    void aStopCancelsAJobThatCannotBeStarted() throws InterruptedException {
        Job slow = submitSlow();

        engine.stopAll();
        result.complete(Optional.of(new RunStart.NotStarted(FakeRunner.FAILURE)));

        JobSnapshot end = slow.await();
        assertThat(end.state()).isEqualTo(JobState.CANCELLED);
        assertThat(end.stopReason()).contains(StopReason.REQUESTED);
        assertThat(end.failedAttempts()).isEqualTo(1);
        assertThat(slow.attempts()).singleElement()
                .satisfies(attempt -> assertThat(attempt.failure()).contains(FakeRunner.FAILURE));
        assertThat(runner.tasks()).hasSize(1);
    }

    @Test
    void closingWaitsForIt() throws InterruptedException {
        Job slow = submitSlow();
        slow.stop();

        CompletableFuture<Void> closed = CompletableFuture.runAsync(engine::close);
        while (!engine.isClosed()) {
            Thread.sleep(1);
        }
        Thread.sleep(50);
        assertThat(closed).isNotDone();
        result.complete(Optional.empty());
        closed.join();

        assertThat(slow.snapshot().state()).isEqualTo(JobState.STOPPED);
        assertThat(slow.snapshot().stopReason()).as("the first reason").contains(StopReason.REQUESTED);
        assertThat(runner.running()).isZero();
    }

    @Test
    void keepsTheReasonWhenTheProgramExits() throws InterruptedException {
        Job slow = submitSlow();

        slow.stop();
        result.complete(Optional.of(new RunStart.Exiting()));

        assertThat(slow.await().state()).isEqualTo(JobState.CANCELLED);
        assertThat(slow.await().stopReason()).contains(StopReason.REQUESTED);
    }

    /** FFmpeg can report before the engine knows that it runs. */
    @Test
    void keepsProgressThatComesBeforeTheEndOfTheStart() throws InterruptedException {
        EarlyRunner early = new EarlyRunner(runner);
        try (JobEngine reporting =
                new JobEngine(early, new ThreadTimers(), EngineSettings.defaults(), ListenerLimits.DEFAULTS)) {
            Job job = reporting.submit("film", command("film"));
            FakeRun run = runner.next();

            assertThat(job.snapshot().progress()).contains(progress(1));
            run.complete();
        }
    }

    /** Reports at once. */
    private record EarlyRunner(FakeRunner runner) implements Runner {

        @Override
        public RunStart start(
                FFmpegTask task,
                Consumer<Progress> listener) {
            RunStart start = runner.start(task, listener);
            listener.accept(progress(1));
            return start;
        }

        @Override
        public boolean isExiting() {
            return false;
        }
    }
}
