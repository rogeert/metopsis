package com.metopsis.engine;

import static com.metopsis.engine.FakeRunner.command;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.metopsis.core.RunResult.Ending;
import com.metopsis.engine.FakeRunner.FakeRun;
import com.metopsis.engine.FakeTimers.FakeTimer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(60)
class RetryTest {

    private static final Duration PAUSE = Duration.ofMinutes(1);

    private final FakeRunner runner = new FakeRunner();
    private final FakeTimers timers = new FakeTimers();
    private JobEngine engine = runner.engine(EngineSettings.defaults().withMaxRunning(1), timers);

    @AfterEach
    void close() {
        runner.endAll();
        engine.close();
    }

    private static JobRequest request(int retries) {
        return JobRequest.of("film", command("film")).withRetries(retries, PAUSE);
    }

    /** Fails the next run, and returns when the job is in its pause. */
    private FakeTimer failNext(Job job) throws InterruptedException {
        int before = job.snapshot().failedAttempts();
        runner.next().fail();
        while (job.snapshot().failedAttempts() == before) {
            Thread.sleep(1);
        }
        return timers.last();
    }

    @Test
    void triesAgainAfterAPause() throws InterruptedException {
        List<String> reported = new CopyOnWriteArrayList<>();
        engine.addListener(job -> reported.add(job.state() + " " + job.failedAttempts()));
        Job job = engine.submit(request(2));
        FakeRun first = runner.next();
        first.report(3);
        first.fail();
        while (job.snapshot().failedAttempts() == 0) {
            Thread.sleep(1);
        }

        JobSnapshot pause = job.snapshot();
        assertThat(pause.state()).isEqualTo(JobState.QUEUED);
        assertThat(pause.failure()).contains(FakeRunner.FAILURE);
        assertThat(pause.startedAt()).isEmpty();
        assertThat(pause.progress()).isEmpty();
        assertThat(pause.errors()).isEmpty();
        assertThat(timers.last().delay()).isEqualTo(PAUSE);
        assertThat(job.await(Duration.ZERO)).isEmpty();

        timers.last().fire();
        assertThat(job.snapshot().state()).isEqualTo(JobState.RUNNING);
        assertThat(job.snapshot().failure()).isEmpty();
        assertThat(job.snapshot().failedAttempts()).isOne();
        runner.next().complete();
        assertThat(job.await().state()).isEqualTo(JobState.COMPLETED);
        engine.close();
        assertThat(reported.stream().distinct())
                .containsExactly("QUEUED 0", "RUNNING 0", "QUEUED 1", "RUNNING 1", "COMPLETED 1");
    }

    /** All attempts but the last let core tidy up, so that the next can start. The last keeps its file. */
    @Test
    void failsWhenNoAttemptIsLeft() throws InterruptedException {
        Job job = engine.submit(request(2));

        failNext(job).fire();
        failNext(job).fire();
        runner.next().fail();

        assertThat(job.await().state()).isEqualTo(JobState.FAILED);
        assertThat(job.await().failedAttempts()).isEqualTo(3);
        assertThat(job.await().errors()).containsExactly("an error");
        assertThat(timers.all()).hasSize(2);
        assertThat(runner.tasks()).containsExactly(command("film").deleteOutputOnFailure(),
                command("film").deleteOutputOnFailure(), command("film"));
    }

    /** Core keeps the file then, so another attempt would only say that it exists. */
    @Test
    void isNotTriedAgainAfterASignalFromSomebodyElse() throws InterruptedException {
        JobFailure signal = new JobFailure("FFmpeg was stopped.", OptionalInt.of(255));
        Job job = engine.submit(request(2));

        runner.next().fail(signal);

        assertThat(job.await().state()).isEqualTo(JobState.FAILED);
        assertThat(job.await().failure()).contains(signal);
        assertThat(timers.all()).isEmpty();
    }

    @Test
    void othersHaveItsTurnDuringThePauseAndThenItComesFirst() throws InterruptedException {
        Job job = engine.submit(request(1));
        Job second = engine.submit("second", command("second"));
        Job third = engine.submit("third", command("third"));

        FakeTimer pause = failNext(job);
        assertThat(second.snapshot().state()).isEqualTo(JobState.RUNNING);
        pause.fire();
        assertThat(job.snapshot().state()).isEqualTo(JobState.QUEUED);

        runner.next().complete();
        second.await();
        assertThat(job.snapshot().state()).isEqualTo(JobState.RUNNING);
        assertThat(third.snapshot().state()).isEqualTo(JobState.QUEUED);
    }

    @Test
    void ignoresProgressOfAnEarlierAttempt() throws InterruptedException {
        Job job = engine.submit(request(1));
        FakeRun first = runner.next();
        first.fail();
        while (timers.all().isEmpty()) {
            Thread.sleep(1);
        }
        first.report(3);
        assertThat(job.snapshot().progress()).isEmpty();

        timers.last().fire();
        first.report(4);
        assertThat(job.snapshot().progress()).isEmpty();
        runner.next().report(1);
        assertThat(job.snapshot().progress()).contains(FakeRunner.progress(1));
    }

    /** It waited only for its next attempt, so it is still wanted after the next start of the program. */
    @Test
    void isCancelledInItsPauseIfTheProgramExits() throws InterruptedException {
        Job paused = engine.submit(request(1));
        failNext(paused);
        engine.submit("other", command("other"));
        FakeRun other = runner.next();

        runner.beginExit();
        other.end(Ending.STOPPED);

        assertThat(paused.await().state()).isEqualTo(JobState.CANCELLED);
        assertThat(paused.await().stopReason()).contains(StopReason.ENGINE_CLOSED);
    }

    @Test
    void goesOnEvenIfTheLogThrows() throws InterruptedException {
        PrintStream original = System.err;
        System.setErr(new PrintStream(OutputStream.nullOutputStream()) {
            @Override
            public void write(byte[] bytes, int from, int length) {
                throw new IllegalStateException("The log is broken.");
            }
        });
        try {
            Job job = engine.submit(request(1));
            Job next = engine.submit("next", command("next"));
            failNext(job).fire();
            runner.next().complete();
            assertThat(next.await().state()).isEqualTo(JobState.COMPLETED);
            runner.next().complete();
            assertThat(job.await().state()).isEqualTo(JobState.COMPLETED);
        } finally {
            System.setErr(original);
        }
    }

    @Test
    void asksTheSourceAgain() throws InterruptedException {
        AtomicInteger calls = new AtomicInteger();
        Job job = engine.submit(JobRequest.of("film", () -> {
            if (calls.incrementAndGet() == 1) {
                throw new IOException("The server is down.");
            }
            return command("film" + calls);
        }).withRetries(2, PAUSE));
        while (timers.all().isEmpty()) {
            Thread.sleep(1);
        }
        assertThat(job.snapshot().failure().orElseThrow().message()).contains("The server is down.");
        assertThat(job.snapshot().failedAttempts()).isOne();

        timers.last().fire();
        failNext(job).fire();
        runner.next().complete();

        assertThat(job.await().state()).isEqualTo(JobState.COMPLETED);
        assertThat(runner.tasks()).extracting(Object::toString).satisfiesExactly(
                second -> assertThat(second).contains("film2"), third -> assertThat(third).contains("film3"));
    }

    @Test
    void doesNotTryAgainWhatCannotGetBetter() throws InterruptedException {
        Job mistake = engine.submit(JobRequest.of("null", () -> null).withRetries(1, PAUSE));
        assertThat(mistake.await().state()).isEqualTo(JobState.FAILED);
        Job error = engine.submit(JobRequest.of("error", () -> {
            throw new StackOverflowError();
        }).withRetries(1, PAUSE));
        assertThat(error.await().state()).isEqualTo(JobState.FAILED);

        Job lost = engine.submit(request(1));
        runner.next().breakDown(new IllegalStateException("unexpected"));
        assertThat(lost.await().state()).isEqualTo(JobState.FAILED);

        FakeRunner refusing =
                new FakeRunner(task -> Optional.of(new RunStart.NotStarted(FakeRunner.FAILURE)));
        engine = refusing.engine(EngineSettings.defaults(), timers);
        assertThat(engine.submit(request(1)).await().failure()).contains(FakeRunner.FAILURE);
        assertThat(timers.all()).isEmpty();
    }

    /** Such as a file that somebody made during the pause. */
    @Test
    void saysBothReasonsIfTheNextStartIsRefused() throws InterruptedException {
        AtomicInteger starts = new AtomicInteger();
        FakeRunner refusing = new FakeRunner(task -> starts.incrementAndGet() == 1 ? Optional.empty()
                : Optional.of(new RunStart.NotStarted(FakeRunner.failure("The file exists already."))));
        engine = refusing.engine(EngineSettings.defaults(), timers);
        Job job = engine.submit(request(3));
        refusing.next().fail();
        while (timers.all().isEmpty()) {
            Thread.sleep(1);
        }

        timers.last().fire();

        assertThat(job.await().state()).isEqualTo(JobState.FAILED);
        assertThat(job.await().failure().orElseThrow().message())
                .contains("The file exists already.", "The attempt before had failed", FakeRunner.FAILURE.message());
        assertThat(job.await().failedAttempts()).isEqualTo(2);
    }

    @Test
    void doesNotTryAgainAfterAStop() throws InterruptedException {
        Job job = engine.submit(request(1));
        FakeRun run = runner.next().keepGoingWhenStopped();
        job.stop();
        run.fail();
        assertThat(job.await().state()).isEqualTo(JobState.FAILED);

        Job limited = engine.submit(request(1).withTimeLimit(PAUSE));
        runner.next();
        timers.last().fire();
        assertThat(limited.await().stopReason()).contains(StopReason.TIME_LIMIT);
        assertThat(timers.all()).hasSize(1);
    }

    @Test
    void canBeStoppedDuringThePause() throws InterruptedException {
        Job one = engine.submit(request(1).withKey(new JobKey("7")));
        FakeTimer firstPause = failNext(one);
        assertThatIllegalArgumentException().isThrownBy(() -> engine.submit(request(1).withKey(new JobKey("7"))));
        one.stop();
        assertThat(one.await().state()).isEqualTo(JobState.CANCELLED);
        assertThat(one.await().stopReason()).contains(StopReason.REQUESTED);
        assertThat(one.await().failure()).isEmpty();
        assertThat(firstPause.isCancelled()).isTrue();
        firstPause.fire();

        Job all = engine.submit(request(1));
        failNext(all);
        engine.stopAll();
        assertThat(all.await().stopReason()).contains(StopReason.REQUESTED);

        Job closed = engine.submit(request(1));
        FakeTimer lastPause = failNext(closed);
        engine.close();
        assertThat(closed.snapshot().stopReason()).contains(StopReason.ENGINE_CLOSED);
        lastPause.fire();
        assertThat(runner.tasks()).hasSize(3);
    }

    /** The first pause must not end the second. */
    @Test
    void aLateTimerDoesNotShortenTheNextPause() throws InterruptedException {
        Job job = engine.submit(request(2));
        FakeTimer first = failNext(job);
        first.fire();
        failNext(job);

        first.fire();

        assertThat(job.snapshot().state()).isEqualTo(JobState.QUEUED);
        assertThat(runner.hasStartedMore()).isFalse();
    }

    /** With Ctrl+C, FFmpeg can be told first and fail. The job goes on after the next start of the program. */
    @Test
    void cancelsInsteadOfAPauseWhenTheProgramIsExiting() throws InterruptedException {
        Job other = engine.submit(request(1));
        failNext(other);
        Job job = engine.submit(request(1));
        Job queued = engine.submit("queued", command("queued"));

        runner.beginExit();
        runner.next().fail();

        for (Job one : List.of(job, queued, other)) {
            assertThat(one.await().state()).isEqualTo(JobState.CANCELLED);
            assertThat(one.await().stopReason()).contains(StopReason.ENGINE_CLOSED);
        }
        assertThat(timers.all()).hasSize(1);
    }
}
