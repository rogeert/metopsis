package com.metopsis.engine;

import static com.metopsis.engine.FakeRunner.command;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.metopsis.core.RunResult.Ending;
import com.metopsis.engine.FakeRunner.FakeRun;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Jobs with a key of their own, and with a task that is made when their turn comes. */
@Timeout(60)
class TaskSourceTest {

    private static final EngineSettings ONE_AT_ONCE = EngineSettings.defaults().withMaxRunning(1);
    private static final JobKey KEY = new JobKey("film-7");

    private final FakeRunner runner = new FakeRunner();
    private final HeldSource source = new HeldSource();
    private JobEngine engine = runner.engine(ONE_AT_ONCE);

    @AfterEach
    void close() {
        source.giveTask(command("unused"));
        runner.endAll();
        engine.close();
    }

    private Job submitPrepared() throws InterruptedException {
        Job job = engine.submit(JobRequest.of("film", source).withKey(KEY));
        source.awaitCall();
        return job;
    }

    private static void assertStillWaits(CompletableFuture<Void> waiting) {
        assertThatExceptionOfType(TimeoutException.class).isThrownBy(() -> waiting.get(200, TimeUnit.MILLISECONDS));
    }

    @Test
    void makesTheTaskWhenTheTurnComes() throws InterruptedException {
        Job first = engine.submit("first", command("first"));
        Job later = engine.submit(JobRequest.of("later", source));
        Job last = engine.submit("last", command("last"));
        assertThat(source.wasCalled()).isFalse();

        runner.next().complete();
        source.awaitCall();
        assertThat(first.snapshot().state()).isEqualTo(JobState.COMPLETED);
        assertThat(later.snapshot().state()).isEqualTo(JobState.QUEUED);
        // The job has its turn, so nobody else starts.
        assertThat(last.snapshot().state()).isEqualTo(JobState.QUEUED);
        assertThat(runner.hasStartedMore()).isFalse();

        source.giveTask(command("later"));
        runner.next().complete();
        assertThat(later.await().state()).isEqualTo(JobState.COMPLETED);
        runner.next().complete();
        assertThat(last.await().state()).isEqualTo(JobState.COMPLETED);
        assertThat(runner.tasks()).containsExactly(command("first"), command("later"), command("last"));
        assertThat(runner.mostRunning()).isEqualTo(1);
    }

    /** A slow database holds up its own job only. */
    @Test
    void otherJobsGoOnWhileASourceWorks() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults());
        submitPrepared();

        Job other = engine.submit("other", command("other"));
        runner.next().complete();

        assertThat(other.await().state()).isEqualTo(JobState.COMPLETED);
        assertThat(engine.snapshots()).hasSize(2);
    }

    @Test
    void failsIfTheTaskCannotBeMade() throws InterruptedException {
        Job job = submitPrepared();
        Job next = engine.submit("next", command("next"));

        String log = CapturedLog.of(() -> {
            source.fail(new IOException("The database is down."));
            job.await();
        });

        JobSnapshot end = job.await();
        assertThat(end.state()).isEqualTo(JobState.FAILED);
        assertThat(end.failure().orElseThrow().message()).contains("couldn't be made", "The database is down.");
        assertThat(end.startedAt()).isEmpty();
        assertThat(log).contains("job 1", "IOException: The database is down.");
        assertThat(next.snapshot().state()).isEqualTo(JobState.RUNNING);
    }

    @Test
    void failsIfTheSourceMakesAMistake() throws InterruptedException {
        List<TaskSource> wrong = List.of(() -> null, () -> {
            throw new StackOverflowError();
        });
        for (TaskSource one : wrong) {
            JobSnapshot end = engine.submit(JobRequest.of("film", one)).await();

            assertThat(end.state()).isEqualTo(JobState.FAILED);
            assertThat(end.failure().orElseThrow().message()).containsAnyOf("returned null", "StackOverflowError");
        }
        assertThat(runner.tasks()).isEmpty();
    }

    @Test
    void cancelsAJobThatItsSourceWithdraws() throws InterruptedException {
        Job job = submitPrepared();

        source.fail(new CancellationException("It no longer waits."));

        assertThat(job.await().state()).isEqualTo(JobState.CANCELLED);
        assertThat(job.await().stopReason()).contains(StopReason.WITHDRAWN);
        assertThat(runner.tasks()).isEmpty();
    }

    @Test
    void aStopCancelsAtOnceButTheTurnIsTakenUntilTheSourceReturns() throws InterruptedException {
        Job job = submitPrepared();
        Job next = engine.submit("next", command("next"));

        job.stop();

        assertThat(job.await().state()).isEqualTo(JobState.CANCELLED);
        assertThat(job.await().stopReason()).contains(StopReason.REQUESTED);
        assertThat(next.snapshot().state()).isEqualTo(JobState.QUEUED);
        source.giveTask(command("film"));
        runner.next();
        assertThat(runner.tasks()).containsExactly(command("next"));
        assertThat(source.interrupts()).isZero();
        assertThat(job.snapshot().state()).isEqualTo(JobState.CANCELLED);
    }

    @Test
    void stopAllCancelsAJobWhoseSourceWorks() throws InterruptedException {
        Job job = submitPrepared();

        engine.stopAll();
        engine.stopAll();

        assertThat(job.await().stopReason()).contains(StopReason.REQUESTED);
    }

    @Test
    void closingInterruptsTheSourceAndWaitsForIt() throws Exception {
        Job job = submitPrepared();

        CompletableFuture<Void> closed = CompletableFuture.runAsync(engine::close);
        assertStillWaits(closed);
        CompletableFuture<Void> closedAgain = CompletableFuture.runAsync(engine::close);
        assertStillWaits(closedAgain);
        // Closing was first, so this changes nothing.
        job.stop();
        engine.stopAll();
        assertThat(job.snapshot().state()).isEqualTo(JobState.QUEUED);

        source.fail(new IOException("interrupted"));
        closed.get(20, TimeUnit.SECONDS);
        closedAgain.get(20, TimeUnit.SECONDS);
        assertThat(job.snapshot().state()).isEqualTo(JobState.CANCELLED);
        assertThat(job.snapshot().stopReason()).contains(StopReason.ENGINE_CLOSED);
        assertThat(source.interrupts()).isEqualTo(1);
    }

    @Test
    void closingDoesNotStartWhatTheSourceStillReturns() throws Exception {
        Job job = submitPrepared();
        CompletableFuture<Void> closed = CompletableFuture.runAsync(engine::close);
        assertStillWaits(closed);

        source.giveTask(command("film"));
        closed.get(20, TimeUnit.SECONDS);

        assertThat(job.snapshot().stopReason()).contains(StopReason.ENGINE_CLOSED);
        assertThat(runner.tasks()).isEmpty();
    }

    /** It may still use what is closed next, such as a database. */
    @Test
    void closingWaitsForTheSourceOfAStoppedJobToo() throws Exception {
        Job job = submitPrepared();
        job.stop();

        CompletableFuture<Void> closed = CompletableFuture.runAsync(engine::close);
        assertStillWaits(closed);
        source.giveTask(command("film"));
        closed.get(20, TimeUnit.SECONDS);

        assertThat(job.snapshot().stopReason()).contains(StopReason.REQUESTED);
    }

    /** Core refuses to probe or start anything then, so the source fails, but the job has only waited. */
    @Test
    void cancelsWhenTheProgramExitsWhileTheSourceWorks() throws InterruptedException {
        Job job = submitPrepared();
        Job next = engine.submit("next", command("next"));

        runner.beginExit();
        source.fail(new IllegalStateException("The JVM is shutting down."));

        for (Job one : List.of(job, next)) {
            assertThat(one.await().state()).isEqualTo(JobState.CANCELLED);
            assertThat(one.await().stopReason()).contains(StopReason.ENGINE_CLOSED);
        }
        assertThat(runner.tasks()).isEmpty();
        assertThatIllegalStateException().isThrownBy(() -> engine.submit("late", command("late")));
    }

    /** Finding of the review: it could save that the job runs. */
    @Test
    void callsNoSourceWhenTheProgramIsExiting() throws InterruptedException {
        engine.submit("first", command("first"));
        Job waiting = engine.submit(JobRequest.of("waiting", source));
        FakeRun run = runner.next();

        runner.beginExit();
        run.end(Ending.STOPPED);

        assertThat(waiting.await().stopReason()).contains(StopReason.ENGINE_CLOSED);
        assertThat(source.wasCalled()).isFalse();
    }

    /** Finding of the review: the job never ended. */
    @Test
    void endsAJobWhoseProblemCannotBePrinted() throws InterruptedException {
        class Unprintable extends RuntimeException {
            private static final long serialVersionUID = 1L;

            @Override
            public String getMessage() {
                throw new IllegalStateException("no message");
            }
        }
        Job fromSource = engine.submit(JobRequest.of("film", () -> {
            throw new Unprintable();
        }));
        assertThat(fromSource.await().failure().orElseThrow().message()).contains("Unprintable");

        Job fromRun = engine.submit("film", command("film"));
        runner.next().breakDown(new Unprintable());
        assertThat(fromRun.await().state()).isEqualTo(JobState.FAILED);
    }

    @Test
    void goesOnWithTheQueueWhenASourceAndTheNextStartsFail() throws InterruptedException {
        FakeRunner refusing = new FakeRunner(task -> task.equals(command("bad"))
                ? Optional.of(new RunStart.NotStarted(FakeRunner.FAILURE)) : Optional.empty());
        engine = refusing.engine(ONE_AT_ONCE);
        submitPrepared();
        engine.submit("bad", command("bad"));
        engine.submit("bad", command("bad"));
        Job good = engine.submit("good", command("good"));

        source.fail(new IOException("The database is down."));

        refusing.next().complete();
        assertThat(good.await().state()).isEqualTo(JobState.COMPLETED);
    }

    @Test
    void anInterruptThatTheSourceLeavesBehindDoesNotReachTheStart() throws InterruptedException {
        engine.submit(JobRequest.of("film", () -> {
            Thread.currentThread().interrupt();
            return command("film");
        }));

        runner.next().complete();

        assertThat(runner.startedInterrupted()).isFalse();
    }

    /** Finding of the review: the first source can be the one whose thread calls the second. */
    @Test
    void aSourceDoesNotSeeTheThreadValuesOfAnother() throws InterruptedException {
        InheritableThreadLocal<String> user = new InheritableThreadLocal<>();
        CompletableFuture<Optional<String>> seen = new CompletableFuture<>();
        engine.submit(JobRequest.of("first", () -> {
            user.set("somebody else");
            source.prepare();
            throw new CancellationException("done");
        }));
        engine.submit(JobRequest.of("second", () -> {
            seen.complete(Optional.ofNullable(user.get()));
            return command("second");
        }));

        source.giveTask(command("unused"));

        assertThat(seen.join()).isEmpty();
    }

    @Test
    void aSourceCannotWaitForItself() throws InterruptedException {
        CompletableFuture<Job> self = new CompletableFuture<>();
        self.complete(engine.submit(JobRequest.of("film", () -> {
            assertThatIllegalStateException().isThrownBy(() -> self.get().await()).withMessageContaining("own job");
            assertThatIllegalStateException().isThrownBy(() -> self.get().await(Duration.ofMinutes(1)));
            assertThatIllegalStateException().isThrownBy(engine::close).withMessageContaining("close its engine");
            return command("film");
        })));

        runner.next().complete();

        assertThat(self.join().await().state()).isEqualTo(JobState.COMPLETED);
        assertThat(engine.submit("still open", command("next")).snapshot().state()).isEqualTo(JobState.RUNNING);
    }

    @Test
    void findsAJobByItsKey() throws InterruptedException {
        JobRequest request = JobRequest.of("film", command("film")).withKey(KEY);
        Job first = engine.submit(request);
        engine.submit("other", command("other"));

        assertThat(engine.find(KEY)).contains(first);
        assertThat(first.snapshot().key()).contains(KEY);
        assertThat(engine.find(new JobKey("another"))).isEmpty();

        FakeRun run = runner.next();
        run.complete();
        first.await();
        assertThat(engine.find(KEY)).contains(first);
        Job second = engine.submit(request);
        assertThat(engine.find(KEY)).contains(second);
    }

    @Test
    void refusesAKeyThatIsInUse() throws InterruptedException {
        JobRequest request = JobRequest.of("again", command("again")).withKey(KEY);
        Job job = submitPrepared();
        assertThatIllegalArgumentException().isThrownBy(() -> engine.submit(request)).withMessageContaining("film-7");

        // What its source still saves must not meet a second job.
        job.stop();
        assertThatIllegalArgumentException().isThrownBy(() -> engine.submit(request));
        assertThat(engine.snapshots()).hasSize(1);

        source.giveTask(command("film"));
        engine.submit("next", command("next"));
        runner.next();
        assertThat(engine.submit(request).snapshot().state()).isEqualTo(JobState.QUEUED);
    }

    /** Dropping the older job must not make the newer one unknown, and a dropped one must not free a key too early. */
    @Test
    void keepsKeysRightWhenJobsAreDropped() throws InterruptedException {
        engine = runner.engine(ONE_AT_ONCE.withKeptFinished(1));
        JobRequest request = JobRequest.of("film", command("film")).withKey(KEY);
        Job first = engine.submit(request);
        runner.next().complete();
        first.await();
        Job second = engine.submit(request);
        engine.submit("queued", command("queued")).stop();
        assertThat(engine.find(first.id())).isEmpty();
        assertThat(engine.find(KEY)).contains(second);
        runner.next().complete();
        second.await();
        engine.submit("queued", command("queued"));
        runner.next().complete();

        Job third = submitPrepared();
        third.stop();
        engine.submit("queued", command("queued")).stop();
        assertThat(engine.find(KEY)).isEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> engine.submit(request));
    }
}
