package com.metopsis.engine;

import static com.metopsis.engine.FakeRunner.awaitRunning;
import static com.metopsis.engine.FakeRunner.command;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.metopsis.core.RunResult.Ending;
import com.metopsis.engine.FakeRunner.FakeRun;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

@Timeout(60)
class DependenciesTest {

    private static final int MANY = 1000;

    private final FakeRunner runner = new FakeRunner();
    private final FakeTimers timers = new FakeTimers();
    private JobEngine engine = runner.engine(EngineSettings.defaults(), timers);

    @AfterEach
    void close() {
        runner.endAll();
        engine.close();
    }

    private static JobRequest request(String name) {
        return JobRequest.of(name, command(name));
    }

    private Job submit(String name, Job... needed) {
        return engine.submit(request(name).withDependencies(needed));
    }

    private static void assertCancelledBecauseOf(Job needed, JobState itsEnd, Job job) throws InterruptedException {
        JobSnapshot end = job.await();
        assertThat(end.state()).isEqualTo(JobState.CANCELLED);
        assertThat(end.stopReason()).contains(StopReason.DEPENDENCY);
        assertThat(end.brokenDependency().orElseThrow().id()).isEqualTo(needed.id());
        assertThat(end.brokenDependency().orElseThrow().end()).contains(itsEnd);
    }

    private static void assertClosed(Job... jobs) throws InterruptedException {
        for (Job job : jobs) {
            assertThat(job.await().state()).isEqualTo(JobState.CANCELLED);
            assertThat(job.await().stopReason()).contains(StopReason.ENGINE_CLOSED);
        }
    }

    @Test
    void waitsUntilAllHaveCompleted() throws InterruptedException {
        Job first = engine.submit(request("first").withKey(new JobKey("7")));
        FakeRun firstRun = runner.next();
        Job second = submit("second");
        FakeRun secondRun = runner.next();
        Job both = submit("both", second, first, second);

        assertThat(both.snapshot().state()).isEqualTo(JobState.QUEUED);
        assertThat(both.snapshot().dependencies()).containsExactly(
                new JobDependency(second.id(), "second", Optional.empty(), Optional.empty()),
                new JobDependency(first.id(), "first", Optional.of(new JobKey("7")), Optional.empty()));

        firstRun.complete();
        first.await();
        assertThat(both.snapshot().state()).isEqualTo(JobState.QUEUED);
        assertThat(both.snapshot().dependencies()).extracting(JobDependency::end)
                .containsExactly(Optional.empty(), Optional.of(JobState.COMPLETED));
        assertThat(runner.hasStartedMore()).isFalse();

        secondRun.end(Ending.COMPLETED, "the film is damaged");
        runner.next().complete();
        assertThat(both.await().state()).isEqualTo(JobState.COMPLETED);
        assertThat(both.await().brokenDependency()).isEmpty();
    }

    @Test
    void asksItsSourceOnlyThen() throws InterruptedException {
        AtomicBoolean wasAsked = new AtomicBoolean();
        Job first = submit("first");
        Job next = engine.submit(JobRequest.of("next", () -> {
            wasAsked.set(true);
            return command("next");
        }).withDependencies(first));
        FakeRun run = runner.next();
        assertThat(wasAsked).isFalse();

        run.complete();

        runner.next().complete();
        assertThat(next.await().state()).isEqualTo(JobState.COMPLETED);
        assertThat(wasAsked).isTrue();
    }

    /** Others have the turn meanwhile, and then the job comes in its old place. */
    @Test
    void holdsNoTurnWhileItWaits() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults().withMaxRunning(1), timers);
        Job first = submit("first");
        Job waiting = submit("waiting", first);
        Job later = submit("later");

        runner.next().complete();

        FakeRun run = runner.next();
        awaitRunning(waiting);
        assertThat(later.snapshot().state()).isEqualTo(JobState.QUEUED);
        run.complete();
        runner.next().complete();
        later.await();
    }

    @ParameterizedTest
    @EnumSource(value = Ending.class, names = {"STOPPED", "ABORTED"})
    void isCancelledIfOneIsStopped(Ending ending) throws InterruptedException {
        Job first = submit("first");
        Job second = submit("second", first);
        Job third = submit("third", second);
        FakeRun run = runner.next().keepGoingWhenStopped();

        first.stop();
        run.end(ending);

        assertCancelledBecauseOf(first, JobState.valueOf(ending.name()), second);
        assertCancelledBecauseOf(second, JobState.CANCELLED, third);
    }

    @Test
    void isCancelledIfOneFailsIsCancelledOrWithdrawn() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults().withMaxRunning(1), timers);
        Job failing = submit("failing");
        Job queued = submit("queued");
        Job withdrawn = engine.submit(JobRequest.of("withdrawn", () -> {
            throw new CancellationException("no longer wanted");
        }));
        Job afterFailing = submit("after failing", queued, failing);
        Job afterQueued = submit("after queued", queued);
        Job afterWithdrawn = submit("after withdrawn", withdrawn);

        queued.stop();
        assertCancelledBecauseOf(queued, JobState.CANCELLED, afterQueued);
        assertCancelledBecauseOf(queued, JobState.CANCELLED, afterFailing);
        Job alsoAfterFailing = submit("also after failing", failing);
        runner.next().fail();
        assertCancelledBecauseOf(failing, JobState.FAILED, alsoAfterFailing);
        assertCancelledBecauseOf(withdrawn, JobState.CANCELLED, afterWithdrawn);
    }

    /** A recording that ends by its limit is shorter than the film, so nothing goes on with it by itself. */
    @Test
    void isCancelledIfOneReachesItsTimeLimit() throws InterruptedException {
        Job limited = engine.submit(request("limited").withTimeLimit(Duration.ofHours(1)));
        Job next = submit("next", limited);
        runner.next();

        timers.last().fire();

        assertCancelledBecauseOf(limited, JobState.STOPPED, next);
    }

    @Test
    void takesJobsThatHaveEndedAndAreNoLongerKept() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults().withKeptFinished(0), timers);
        List<String> reported = new CopyOnWriteArrayList<>();
        Job completed = submit("completed");
        runner.next().complete();
        completed.await();
        Job failed = submit("failed");
        runner.next().fail();
        failed.await();
        engine.addListener(job -> reported.add(job.name() + " " + job.state()));

        Job good = submit("good", completed);
        runner.next().complete();
        assertThat(good.await().state()).isEqualTo(JobState.COMPLETED);
        assertCancelledBecauseOf(failed, JobState.FAILED, submit("bad", completed, failed));

        engine.close();
        assertThat(reported).containsSubsequence("bad QUEUED", "bad CANCELLED");
    }

    @Test
    void refusesJobsOfAnotherEngineAndAfterTheEnd() throws InterruptedException {
        try (JobEngine other = new FakeRunner().engine(EngineSettings.defaults())) {
            Job foreign = other.submit("foreign", command("foreign"));
            assertThatIllegalArgumentException().isThrownBy(() -> submit("film", foreign))
                    .withMessageContaining("another engine");
        }
        assertThat(engine.snapshots()).isEmpty();
        Job job = submit("film");
        engine.close();
        assertThatIllegalStateException().isThrownBy(() -> submit("next", job));
    }

    @Test
    void waitsThroughThePauseOfAnother() throws InterruptedException {
        Job first = engine.submit(request("first").withRetries(1, Duration.ofMinutes(1)));
        Job next = submit("next", first);
        runner.next().fail();
        while (timers.all().isEmpty()) {
            Thread.sleep(1);
        }
        assertThat(next.snapshot().state()).isEqualTo(JobState.QUEUED);

        timers.last().fire();
        runner.next().complete();

        runner.next().complete();
        assertThat(next.await().state()).isEqualTo(JobState.COMPLETED);
        assertThat(runner.tasks()).hasSize(3);
    }

    @Test
    void canBeStoppedWhileItWaits() throws InterruptedException {
        Job first = submit("first");
        Job next = submit("next", first);
        FakeRun run = runner.next();

        next.stop();
        run.complete();
        first.await();

        assertThat(next.await().stopReason()).contains(StopReason.REQUESTED);
        assertThat(next.await().brokenDependency()).isEmpty();
        assertThat(runner.hasStartedMore()).isFalse();
    }

    /** All were stopped by the same call, so all have the same reason. */
    @Test
    void stopAllAndCloseGiveTheirOwnReason() throws InterruptedException {
        HeldSource source = new HeldSource();
        Job paused = engine.submit(request("paused").withRetries(1, Duration.ofMinutes(1)));
        runner.next().fail();
        while (timers.all().isEmpty()) {
            Thread.sleep(1);
        }
        Job running = submit("running");
        Job prepared = engine.submit(JobRequest.of("prepared", source));
        Job last = submit("last", submit("after paused", paused), submit("after running", running),
                submit("after prepared", prepared));

        engine.stopAll();

        assertThat(last.await().stopReason()).contains(StopReason.REQUESTED);
        assertThat(engine.snapshots()).filteredOn(job -> job.state().isFinished()).isNotEmpty()
                .allMatch(job -> job.stopReason().equals(Optional.of(StopReason.REQUESTED)));
        source.giveTask(command("unused"));

        Job again = submit("again");
        Job next = submit("next", again);
        engine.close();
        assertClosed(next);
    }

    /** An application must find them waiting after its next start, not cancelled. */
    @ParameterizedTest
    @EnumSource(value = JobState.class, names = {"STOPPED", "ABORTED", "FAILED"})
    void whatWaitsIsNotLostWhenTheProgramExits(JobState itsEnd) throws InterruptedException {
        Job first = submit("first");
        Job second = submit("second", first);
        Job third = submit("third", second);
        FakeRun run = runner.next();

        runner.beginExit();
        if (itsEnd == JobState.FAILED) {
            run.fail();
        } else {
            run.end(Ending.valueOf(itsEnd.name()));
        }

        assertThat(first.await().state()).isEqualTo(itsEnd);
        assertClosed(second, third);
        assertThatIllegalStateException().isThrownBy(() -> submit("late"));
    }

    /** The shutdown hook of an application can stop a job before the engine knows of the exit. */
    @Test
    void endsEachJobOnceIfAStopShowsThatTheProgramExits() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults().withMaxRunning(1), timers);
        List<JobId> ended = new CopyOnWriteArrayList<>();
        engine.addListener(job -> {
            if (job.state().isFinished()) {
                ended.add(job.id());
            }
        });
        Job first = submit("first");
        Job old = submit("old");
        Job second = submit("second", first);
        Job third = submit("third", second);
        runner.next();

        runner.beginExit();
        second.stop();

        assertThat(second.await().stopReason()).contains(StopReason.REQUESTED);
        assertClosed(old, third);
        engine.close();
        assertThat(first.await().state()).isEqualTo(JobState.STOPPED);
        assertThat(ended).containsExactlyInAnyOrder(first.id(), old.id(), second.id(), third.id());
    }

    /** Otherwise it would be cancelled for good because of the exit. */
    @Test
    void takesNoJobAfterOneThatTheExitHasEnded() throws InterruptedException {
        Job first = submit("first");
        FakeRun run = runner.next();
        runner.beginExit();
        run.fail();
        assertThat(first.await().state()).isEqualTo(JobState.FAILED);

        assertThatIllegalStateException().isThrownBy(() -> submit("second", first));
    }

    /** The exit can also show at the start of the job that others need. */
    @Test
    void whatWaitsIsNotLostIfAStartIsRefusedByTheExit() throws InterruptedException {
        FakeRunner exiting = new FakeRunner(task -> Optional.of(new RunStart.Exiting()));
        CountDownLatch wanted = new CountDownLatch(1);
        try (JobEngine other = exiting.engine(EngineSettings.defaults(), timers)) {
            Job first = other.submit(JobRequest.of("first", () -> {
                Uninterrupted.run(wanted::await);
                return command("first");
            }));
            Job second = other.submit(request("second").withDependencies(first));
            wanted.countDown();

            assertClosed(first, second);
        }
    }

    @Test
    void whatWaitsIsNotLostIfTheExitComesWhileASourceWorks() throws InterruptedException {
        CountDownLatch wanted = new CountDownLatch(1);
        Job first = engine.submit(JobRequest.of("first", () -> {
            Uninterrupted.run(wanted::await);
            throw new IllegalStateException("core refuses to work now");
        }));
        Job second = submit("second", first);
        runner.beginExit();
        wanted.countDown();

        assertClosed(first, second);
    }

    @Test
    void tellsWhenANeededJobHasCompleted() throws InterruptedException {
        List<JobSnapshot> heard = new CopyOnWriteArrayList<>();
        engine.addListener(heard::add);
        Job first = submit("first");
        Job other = submit("other");
        Job last = submit("last", first, other);
        runner.next("first").complete();
        first.await();
        runner.next().complete();
        runner.next().complete();
        last.await();
        engine.close();

        assertThat(heard).filteredOn(job -> job.id().equals(last.id()) && job.state() == JobState.QUEUED)
                .extracting(job -> job.dependencies().stream().filter(needed -> needed.end().isPresent()).count())
                .contains(0L, 1L, 2L);
    }

    @Test
    void doesNotHoldTheJobsThatWereNeeded() {
        Job first = submit("first");
        assertThat(submit("second", first).request().dependencies()).isEmpty();
    }

    @Test
    void endsALongChainAndAWideFanInOneGo() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults().withKeptFinished(0), timers);
        List<JobId> ended = new CopyOnWriteArrayList<>();
        engine.addListener(job -> {
            if (job.state().isFinished()) {
                ended.add(job.id());
            }
        });
        Job first = submit("first");
        List<Job> all = new ArrayList<>(List.of(first));
        for (int i = 0; i < MANY; i++) {
            all.add(submit("chain", all.getLast()));
        }
        for (int i = 0; i < MANY; i++) {
            all.add(submit("fan", first));
        }

        runner.next().fail();

        for (Job job : all.subList(1, all.size())) {
            assertThat(job.await().stopReason()).contains(StopReason.DEPENDENCY);
        }
        assertThat(engine.snapshots()).isEmpty();
        engine.close();
        assertThat(ended).hasSize(all.size()).doesNotHaveDuplicates();
    }

    @Test
    void aSecondCallReplacesTheFirst() throws InterruptedException {
        Job first = submit("first");
        Job second = submit("second");

        Job job = engine.submit(request("job").withDependencies(first).withDependencies(List.of(second)));

        assertThat(job.snapshot().dependencies()).extracting(JobDependency::id).containsExactly(second.id());
    }
}
