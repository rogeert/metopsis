package com.metopsis.engine;

import static com.metopsis.engine.FakeRunner.command;
import static com.metopsis.engine.FakeRunner.progress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.metopsis.core.RunResult.Ending;
import com.metopsis.engine.FakeRunner.FakeRun;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(60)
class JobEngineTest {

    private static final EngineSettings ONE_AT_ONCE = EngineSettings.defaults().withMaxRunning(1);

    private final FakeRunner runner = new FakeRunner();
    private JobEngine engine = runner.engine(ONE_AT_ONCE);

    @AfterEach
    void close() {
        runner.endAll();
        engine.close();
    }

    private Job submit(String name) {
        return engine.submit(name, command(name));
    }

    private static JobState stateOf(Job job) {
        return job.snapshot().state();
    }

    @Test
    void runsAJobAndTellsEverythingAboutIt() throws InterruptedException {
        Job job = submit("film");
        assertThat(stateOf(job)).isEqualTo(JobState.RUNNING);
        assertThat(job.snapshot().progress()).isEmpty();
        FakeRun run = runner.next();

        run.report(3);
        assertThat(job.snapshot().progress()).contains(progress(3));
        assertThat(job.snapshot().errors()).isEmpty();
        run.end(Ending.COMPLETED, "damaged input");

        JobSnapshot end = job.await();
        assertThat(end.id()).isEqualTo(job.id()).isEqualTo(new JobId(1));
        assertThat(end.name()).isEqualTo("film");
        assertThat(end.state()).isEqualTo(JobState.COMPLETED);
        assertThat(end.progress()).contains(progress(9));
        assertThat(end.errors()).containsExactly("damaged input");
        assertThat(end.failure()).isEmpty();
        assertThat(end.startedAt().orElseThrow()).isAfterOrEqualTo(end.submittedAt());
        assertThat(end.finishedAt().orElseThrow()).isAfterOrEqualTo(end.startedAt().orElseThrow());
        assertThat(runner.tasks()).containsExactly(command("film"));
    }

    @Test
    void namesTheProcessOnlyWhileTheJobRuns() throws InterruptedException {
        Job running = submit("film");
        Job waiting = submit("next");

        assertThat(running.process()).contains(FakeRunner.PROCESS);
        assertThat(waiting.process()).isEmpty();
        runner.next().complete();
        running.await();
        assertThat(running.process()).isEmpty();
        assertThat(waiting.process()).contains(FakeRunner.PROCESS);
    }

    @Test
    void runsAFewAtOnceInTheOrderOfSubmission() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults());
        List<Job> jobs = IntStream.rangeClosed(1, 5).mapToObj(i -> submit("film" + i)).toList();
        assertThat(jobs).extracting(JobEngineTest::stateOf)
                .containsExactly(
                        JobState.RUNNING, JobState.RUNNING, JobState.QUEUED, JobState.QUEUED, JobState.QUEUED);
        FakeRun first = runner.next();
        FakeRun second = runner.next();

        second.complete();
        jobs.get(1).await();

        assertThat(jobs).extracting(JobEngineTest::stateOf)
                .containsExactly(
                        JobState.RUNNING, JobState.COMPLETED, JobState.RUNNING, JobState.QUEUED, JobState.QUEUED);
        first.complete();
        for (int i = 0; i < 3; i++) {
            runner.next().complete();
        }
        for (Job job : jobs) {
            assertThat(job.await().state()).isEqualTo(JobState.COMPLETED);
        }
        assertThat(runner.tasks())
                .containsExactly(command("film1"), command("film2"), command("film3"), command("film4"),
                        command("film5"));
        assertThat(runner.mostRunning()).isEqualTo(2);
    }

    @Test
    void reportsAFailureAndGoesOn() throws InterruptedException {
        Job failing = submit("bad");
        Job next = submit("good");

        runner.next().fail();

        JobSnapshot end = failing.await();
        assertThat(end.state()).isEqualTo(JobState.FAILED);
        assertThat(end.failure()).contains(FakeRunner.FAILURE);
        assertThat(end.errors()).containsExactly("an error");
        assertThat(stateOf(next)).isEqualTo(JobState.RUNNING);
    }

    @Test
    void failsAJobThatCannotBeStartedWithoutEverRunningIt() throws InterruptedException {
        JobFailure reason = new JobFailure("FFmpeg can't be started.", OptionalInt.empty());
        FakeRunner refusing = new FakeRunner(command -> command.equals(command("good"))
                ? Optional.empty()
                : Optional.of(new RunStart.NotStarted(reason)));
        engine = refusing.engine(ONE_AT_ONCE);

        List<Job> bad = List.of(submit("bad1"), submit("bad2"));
        Job good = submit("good");

        for (Job job : bad) {
            assertThat(job.await().state()).isEqualTo(JobState.FAILED);
            assertThat(job.await().failure()).contains(reason);
            assertThat(job.await().startedAt()).isEmpty();
        }
        assertThat(stateOf(good)).isEqualTo(JobState.RUNNING);
    }

    @Test
    void triesTheNextJobsWhenQueuedOnesCannotBeStarted() throws InterruptedException {
        FakeRunner refusing = new FakeRunner(command -> command.toString().contains("bad")
                ? Optional.of(new RunStart.NotStarted(FakeRunner.FAILURE))
                : Optional.empty());
        engine = refusing.engine(ONE_AT_ONCE);
        submit("first");
        List<Job> bad = List.of(submit("bad1"), submit("bad2"), submit("bad3"));
        Job last = submit("last");

        refusing.next().complete();
        refusing.next();

        assertThat(bad).extracting(JobEngineTest::stateOf).containsOnly(JobState.FAILED);
        assertThat(stateOf(last)).isEqualTo(JobState.RUNNING);
    }

    @Test
    void survivesProblemsThatNobodyExpects() throws InterruptedException {
        FakeRunner broken = new FakeRunner(command -> {
            throw new AssertionError("a test problem, not a real one");
        });
        engine = broken.engine(ONE_AT_ONCE);
        String startLog = CapturedLog.of(() -> assertThat(submit("start").await().failure().orElseThrow().message())
                .contains("unexpected problem", "AssertionError: a test problem", "The log has the details"));
        assertThat(startLog).contains("Job 1", "a test problem");

        engine = runner.engine(ONE_AT_ONCE);
        Job failing = submit("broken");
        Job next = submit("next");
        String log = CapturedLog.of(() -> {
            runner.next().breakDown(new IllegalArgumentException("the real cause"));
            failing.await();
        });

        assertThat(failing.await().state()).isEqualTo(JobState.FAILED);
        assertThat(log).contains("Job 1", "the real cause");
        assertThat(stateOf(next)).isEqualTo(JobState.RUNNING);
    }

    @Test
    void listsAndFindsJobsInTheOrderOfSubmission() throws InterruptedException {
        Job first = submit("a");
        Job second = submit("b");
        Job third = submit("b");
        second.stop();

        assertThat(engine.snapshots()).containsExactly(first.snapshot(), second.snapshot(), third.snapshot());
        assertThat(engine.find(new JobId(3))).contains(third);
        assertThat(engine.find(new JobId(4))).isEmpty();
    }

    @Test
    void dropsTheJobThatFinishedFirst() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults().withMaxRunning(2).withKeptFinished(1));
        Job slow = submit("slow");
        Job quick = submit("quick");
        Job waiting = submit("waiting");
        FakeRun slowRun = runner.next();
        runner.next().complete();
        quick.await();
        assertThat(engine.find(quick.id())).contains(quick);

        slowRun.complete();
        slow.await();

        assertThat(engine.find(quick.id())).isEmpty();
        assertThat(engine.snapshots()).containsExactly(slow.snapshot(), waiting.snapshot());
        assertThat(quick.snapshot().state()).isEqualTo(JobState.COMPLETED);
        assertThat(quick.await()).isEqualTo(quick.snapshot());
        quick.stop();
        assertThat(stateOf(quick)).isEqualTo(JobState.COMPLETED);
    }

    @Test
    void canKeepNoFinishedJobs() throws InterruptedException {
        engine = runner.engine(ONE_AT_ONCE.withKeptFinished(0));
        Job job = submit("film");

        runner.next().complete();

        assertThat(job.await().state()).isEqualTo(JobState.COMPLETED);
        assertThat(engine.snapshots()).isEmpty();
    }

    @Test
    void stopsARunningJob() throws InterruptedException {
        Job job = submit("film");
        FakeRun run = runner.next().keepGoingWhenStopped();

        job.stop();
        job.stop();

        assertThat(stateOf(job)).isEqualTo(JobState.STOPPING);
        assertThat(run.stops()).isEqualTo(1);
        run.report(5);
        assertThat(job.snapshot().progress()).contains(progress(5));
        run.end(Ending.STOPPED);
        assertThat(job.await().state()).isEqualTo(JobState.STOPPED);
    }

    @Test
    void takesTheEndingFromCoreEvenAfterAStop() throws InterruptedException {
        for (Ending ending : Ending.values()) {
            Job job = submit("film");
            FakeRun run = runner.next().keepGoingWhenStopped();
            job.stop();

            run.end(ending, "an error");

            assertThat(job.await().state().name()).isEqualTo(ending.name());
            assertThat(job.await().errors()).containsExactly("an error");
        }
        Job job = submit("film");
        FakeRun run = runner.next().keepGoingWhenStopped();
        job.stop();
        run.fail();
        assertThat(job.await().state()).isEqualTo(JobState.FAILED);
    }

    @Test
    void acceptsThatCoreStoppedARunByItself() throws InterruptedException {
        Job job = submit("film");

        runner.next().end(Ending.ABORTED);

        assertThat(job.await().state()).isEqualTo(JobState.ABORTED);
        assertThat(job.await().stopReason()).contains(StopReason.ENGINE_CLOSED);
    }

    @Test
    void cancelsAQueuedJobWithoutStartingIt() throws InterruptedException {
        submit("first");
        Job queued = submit("second");
        Job last = submit("third");

        queued.stop();

        assertThat(queued.await().state()).isEqualTo(JobState.CANCELLED);
        assertThat(queued.await().startedAt()).isEmpty();
        runner.next().complete();
        runner.next();
        assertThat(stateOf(last)).isEqualTo(JobState.RUNNING);
        assertThat(runner.tasks()).containsExactly(command("first"), command("third"));
    }

    @Test
    void ignoresAStopAndProgressAfterTheEnd() throws InterruptedException {
        Job job = submit("film");
        FakeRun run = runner.next();
        run.complete();
        JobSnapshot end = job.await();

        job.stop();
        run.report(1);

        assertThat(job.snapshot()).isEqualTo(end);
        assertThat(run.stops()).isZero();
    }

    @Test
    void stopsAllAndTakesNewJobs() throws InterruptedException {
        Job running = submit("first");
        List<Job> queued = List.of(submit("second"), submit("third"));

        engine.stopAll();

        assertThat(running.await().state()).isEqualTo(JobState.STOPPED);
        assertThat(queued).extracting(JobEngineTest::stateOf).containsOnly(JobState.CANCELLED);
        assertThat(runner.tasks()).containsExactly(command("first"));
        assertThat(stateOf(submit("new"))).isEqualTo(JobState.RUNNING);
    }

    @Test
    void stopAllDoesNotWait() throws InterruptedException {
        Job job = submit("film");
        FakeRun run = runner.next().keepGoingWhenStopped();

        engine.stopAll();
        engine.stopAll();

        assertThat(stateOf(job)).isEqualTo(JobState.STOPPING);
        assertThat(run.stops()).isEqualTo(1);
        run.end(Ending.STOPPED);
    }

    /** Finding of the review: submitting must not join in when many jobs in the queue can't be started. */
    @Test
    void submittingDoesNotWaitForARowOfFailingStarts() throws InterruptedException {
        CountDownLatch failing = new CountDownLatch(1);
        FakeRunner refusing = new FakeRunner(command -> {
            if (!command.equals(command("bad"))) {
                return Optional.empty();
            }
            failing.countDown();
            Uninterrupted.run(() -> TimeUnit.MILLISECONDS.sleep(10));
            return Optional.of(new RunStart.NotStarted(FakeRunner.FAILURE));
        });
        engine = refusing.engine(ONE_AT_ONCE);
        submit("first");
        Job lastBad = IntStream.range(0, 200).mapToObj(i -> submit("bad")).toList().getLast();
        refusing.next().complete();
        failing.await();

        submit("new");

        assertThat(stateOf(lastBad)).isEqualTo(JobState.QUEUED);
    }

    @Test
    void runsTheHighestPriorityFirstAndEqualsInTheOrderOfSubmission() throws InterruptedException {
        submit("first");
        for (JobPriority priority : List.of(JobPriority.LOW, JobPriority.NORMAL, JobPriority.HIGH)) {
            engine.submit(JobRequest.of("a", command(priority + "1")).withPriority(priority));
            engine.submit(JobRequest.of("a", command(priority + "2")).withPriority(priority));
        }
        submit("last");

        for (int i = 0; i < 8; i++) {
            runner.next().complete();
        }

        assertThat(runner.tasks()).containsExactly(command("first"), command("HIGH1"), command("HIGH2"),
                command("NORMAL1"), command("NORMAL2"), command("last"), command("LOW1"), command("LOW2"));
        assertThat(engine.snapshots()).extracting(job -> job.id().value()).isSorted();
    }

    @Test
    void aHighPriorityInterruptsNobody() throws InterruptedException {
        Job running = submit("first");
        FakeRun run = runner.next();

        Job urgent = engine.submit(JobRequest.of("urgent", command("urgent")).withPriority(JobPriority.HIGH));

        assertThat(stateOf(running)).isEqualTo(JobState.RUNNING);
        assertThat(run.stops()).isZero();
        assertThat(stateOf(urgent)).isEqualTo(JobState.QUEUED);
    }

    @Test
    void waitsForALimitedTime() throws InterruptedException {
        Job job = submit("film");

        assertThat(job.await(Duration.ZERO)).isEmpty();
        assertThat(job.await(Duration.ofMillis(20))).isEmpty();
        assertThat(stateOf(job)).isEqualTo(JobState.RUNNING);

        runner.next().complete();
        assertThat(job.await(Duration.ofSeconds(Long.MAX_VALUE))).contains(job.await());
        assertThat(job.await(Duration.ZERO)).contains(job.snapshot());
        assertThatIllegalArgumentException()
                .isThrownBy(() -> job.await(Duration.ofSeconds(-1)))
                .withMessageContaining("PT-1S");
    }

    @Test
    void anInterruptEndsOnlyTheWaiting() throws InterruptedException {
        Job job = submit("film");

        Thread.currentThread().interrupt();
        assertThatExceptionOfType(InterruptedException.class).isThrownBy(job::await);
        Thread.currentThread().interrupt();
        assertThatExceptionOfType(InterruptedException.class).isThrownBy(() -> job.await(Duration.ofMinutes(1)));

        assertThat(stateOf(job)).isEqualTo(JobState.RUNNING);
    }

    @Test
    void closesWhenAllJobsHaveEnded() throws Exception {
        Job running = submit("first");
        Job queued = submit("second");
        FakeRun run = runner.next().keepGoingWhenStopped();

        CompletableFuture<Void> closed = CompletableFuture.runAsync(engine::close);
        assertThatExceptionOfType(TimeoutException.class).isThrownBy(() -> closed.get(200, TimeUnit.MILLISECONDS));
        assertThat(run.stops()).isEqualTo(1);
        assertThat(stateOf(queued)).isEqualTo(JobState.CANCELLED);
        CompletableFuture<Void> closedAgain = CompletableFuture.runAsync(engine::close);
        assertThatExceptionOfType(TimeoutException.class)
                .isThrownBy(() -> closedAgain.get(200, TimeUnit.MILLISECONDS));

        run.end(Ending.STOPPED);
        closed.get(20, TimeUnit.SECONDS);
        closedAgain.get(20, TimeUnit.SECONDS);

        assertThat(stateOf(running)).isEqualTo(JobState.STOPPED);
        assertThat(engine.snapshots()).hasSize(2);
        assertThat(engine.find(queued.id())).contains(queued);
        engine.stopAll();
        queued.stop();
        assertThatIllegalStateException().isThrownBy(() -> submit("late")).withMessageContaining("engine is closed");
    }

    @Test
    void closesEvenWhenInterruptedAndKeepsTheInterrupt() throws InterruptedException {
        Job job = submit("film");
        FakeRun run = runner.next().keepGoingWhenStopped();
        CompletableFuture.delayedExecutor(200, TimeUnit.MILLISECONDS).execute(() -> run.end(Ending.STOPPED));

        Thread.currentThread().interrupt();
        engine.close();

        assertThat(Thread.interrupted()).isTrue();
        assertThat(stateOf(job)).isEqualTo(JobState.STOPPED);
    }

    @Test
    void cancelsTheQueueWhenTheProgramIsExiting() throws InterruptedException {
        FakeRunner exiting = new FakeRunner(command ->
                command.equals(command("first")) ? Optional.empty() : Optional.of(new RunStart.Exiting()));
        engine = exiting.engine(ONE_AT_ONCE);
        submit("first");
        List<Job> queued = List.of(submit("second"), submit("third"), submit("fourth"));

        exiting.next().complete();

        for (Job job : queued) {
            assertThat(job.await().state()).isEqualTo(JobState.CANCELLED);
            assertThat(job.await().stopReason()).contains(StopReason.ENGINE_CLOSED);
        }
        assertThat(exiting.tasks()).hasSize(2);
        assertThatIllegalStateException()
                .isThrownBy(() -> submit("late"))
                .withMessageContaining("the program is exiting");
    }

    /** Core stops them itself then, and has less time for it. */
    @Test
    void leavesRunningJobsToCoreWhenTheProgramIsExiting() throws InterruptedException {
        FakeRunner exiting = new FakeRunner(command ->
                command.equals(command("late")) ? Optional.of(new RunStart.Exiting()) : Optional.empty());
        engine = exiting.engine(EngineSettings.defaults());
        Job running = submit("first");
        FakeRun run = exiting.next();

        assertThat(submit("late").await().state()).isEqualTo(JobState.CANCELLED);

        assertThat(stateOf(running)).isEqualTo(JobState.RUNNING);
        assertThat(run.stops()).isZero();
    }

    @Test
    void saysThatAUserStoppedAJob() throws InterruptedException {
        Job stopped = submit("first");
        Job cancelled = submit("second");
        FakeRun run = runner.next().keepGoingWhenStopped();

        engine.stopAll();
        assertThat(stopped.snapshot().stopReason()).contains(StopReason.REQUESTED);
        run.end(Ending.ABORTED);

        assertThat(stopped.await().stopReason()).contains(StopReason.REQUESTED);
        assertThat(cancelled.await().stopReason()).contains(StopReason.REQUESTED);
    }

    @Test
    void saysThatClosingTheEngineStoppedAJob() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults());
        Job stopped = submit("first");
        Job byUser = submit("second");
        Job cancelled = submit("third");
        runner.next();
        FakeRun second = runner.next().keepGoingWhenStopped();
        byUser.stop();
        CompletableFuture<Void> closed = CompletableFuture.runAsync(engine::close);
        assertThat(cancelled.await().stopReason()).contains(StopReason.ENGINE_CLOSED);
        second.end(Ending.STOPPED);
        closed.join();

        assertThat(stopped.await().stopReason()).contains(StopReason.ENGINE_CLOSED);
        assertThat(byUser.await().stopReason()).contains(StopReason.REQUESTED);
    }

    @Test
    void givesNoReasonIfTheJobEndedByItselfAfterAll() throws InterruptedException {
        for (Consumer<FakeRun> end : List.<Consumer<FakeRun>>of(FakeRun::complete, FakeRun::fail)) {
            Job job = submit("film");
            FakeRun run = runner.next().keepGoingWhenStopped();
            job.stop();

            end.accept(run);

            assertThat(job.await().stopReason()).isEmpty();
        }
    }

    @Test
    void rejectsABlankName() {
        assertThatIllegalArgumentException().isThrownBy(() -> submit(" ")).withMessageContaining("isn't blank");
        assertThat(engine.snapshots()).isEmpty();
    }

    @Test
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> engine.submit(null, command("film")));
        assertThatNullPointerException().isThrownBy(() -> engine.submit("film", null));
        assertThatNullPointerException().isThrownBy(() -> engine.find((JobId) null));
        assertThatNullPointerException().isThrownBy(() -> engine.addListener(null));
        assertThatNullPointerException().isThrownBy(() -> engine.removeListener(null));
        assertThatNullPointerException().isThrownBy(() -> JobEngine.create(null));
        assertThat(engine.snapshots()).isEmpty();
    }
}
