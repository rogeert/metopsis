package com.metopsis.engine;

import static com.metopsis.engine.FakeRunner.command;
import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.engine.FakeRunner.FakeRun;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Lets things happen at the same moment, many times. */
@Timeout(60)
class JobRacesTest {

    private static final int TIMES = 100;

    private final FakeRunner runner = new FakeRunner();

    /** Runs the actions at the same moment and waits for all; a problem in one fails the test. */
    private static void together(List<Callable<?>> actions) throws Exception {
        CyclicBarrier start = new CyclicBarrier(actions.size());
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> all = new ArrayList<>();
            for (Callable<?> action : actions) {
                all.add(threads.submit(() -> {
                    start.await();
                    return action.call();
                }));
            }
            for (Future<?> one : all) {
                one.get();
            }
        }
    }

    private static Callable<?> action(Runnable action) {
        return Executors.callable(action);
    }

    @RepeatedTest(TIMES)
    void stopMeetsTheEnd() throws Exception {
        try (JobEngine engine = runner.engine(EngineSettings.defaults())) {
            Job job = engine.submit("film", command("film"));
            FakeRun run = runner.next();

            together(List.of(action(job::stop), action(run::complete), job::await, action(job::stop), job::await));

            assertThat(job.snapshot().state()).isIn(JobState.COMPLETED, JobState.STOPPED);
            assertThat(run.stops()).isLessThanOrEqualTo(1);
        }
        assertThat(runner.running()).isZero();
    }

    @RepeatedTest(TIMES)
    void stopMeetsTheStart() throws Exception {
        try (JobEngine engine = runner.engine(EngineSettings.defaults().withMaxRunning(1))) {
            engine.submit("first", command("first"));
            Job next = engine.submit("next", command("next"));
            FakeRun first = runner.next();

            together(List.of(action(first::complete), action(next::stop), next::await));

            boolean started = runner.hasStartedMore();
            assertThat(next.snapshot().state()).isEqualTo(started ? JobState.STOPPED : JobState.CANCELLED);
        }
        assertThat(runner.running()).isZero();
    }

    @RepeatedTest(TIMES)
    void stopMeetsTheReturnOfTheSource() throws Exception {
        try (JobEngine engine = runner.engine(EngineSettings.defaults().withMaxRunning(1))) {
            HeldSource source = new HeldSource();
            Job job = engine.submit(JobRequest.of("film", source));
            Job next = engine.submit("next", command("next"));
            source.awaitCall();

            together(List.of(action(() -> source.giveTask(command("film"))), action(job::stop), job::await));

            assertThat(job.snapshot().state()).isIn(JobState.CANCELLED, JobState.STOPPED);
            assertThat(job.snapshot().stopReason()).contains(StopReason.REQUESTED);
            FakeRun last = runner.next();
            if (job.snapshot().state() == JobState.STOPPED) {
                last = runner.next();
            }
            last.complete();
            assertThat(next.await().state()).isEqualTo(JobState.COMPLETED);
        }
        assertThat(runner.mostRunning()).isEqualTo(1);
    }

    @RepeatedTest(TIMES)
    void closeMeetsTheReturnOfTheSource() throws Exception {
        JobEngine engine = runner.engine(EngineSettings.defaults());
        HeldSource source = new HeldSource();
        Job job = engine.submit(JobRequest.of("film", source));
        source.awaitCall();

        together(List.of(action(() -> source.giveTask(command("film"))), action(engine::close), action(engine::close)));

        assertThat(job.snapshot().state()).isIn(JobState.CANCELLED, JobState.STOPPED);
        assertThat(job.snapshot().stopReason()).contains(StopReason.ENGINE_CLOSED);
        assertThat(runner.running()).isZero();
    }

    /** Whatever comes first, the job ends once and nothing of it is left. */
    @RepeatedTest(TIMES)
    void stopMeetsTheEndOfThePause() throws Exception {
        FakeTimers timers = new FakeTimers();
        try (JobEngine engine = runner.engine(EngineSettings.defaults(), timers)) {
            Job job = pausing(engine, timers);

            together(List.of(action(timers.last()::fire), action(job::stop), action(timers.last()::fire), job::await));

            assertThat(job.snapshot().state())
                    .isEqualTo(runner.tasks().size() == 1 ? JobState.CANCELLED : JobState.STOPPED);
            assertThat(job.snapshot().stopReason()).contains(StopReason.REQUESTED);
        }
        assertThat(runner.running()).isZero();
    }

    @RepeatedTest(TIMES)
    void closeMeetsTheEndOfThePause() throws Exception {
        FakeTimers timers = new FakeTimers();
        JobEngine engine = runner.engine(EngineSettings.defaults(), timers);
        Job job = pausing(engine, timers);

        together(List.of(action(timers.last()::fire), action(engine::close)));

        assertThat(job.snapshot().state().isFinished()).isTrue();
        assertThat(job.snapshot().stopReason()).contains(StopReason.ENGINE_CLOSED);
        assertThat(runner.running()).isZero();
    }

    private Job pausing(JobEngine engine, FakeTimers timers) throws InterruptedException {
        Job job = engine.submit(JobRequest.of("film", command("film")).withRetries(1, Duration.ZERO));
        runner.next().fail();
        while (timers.all().isEmpty()) {
            Thread.sleep(1);
        }
        return job;
    }

    /** The end of the first is either known at the submission, or reported to the one that waits. */
    @RepeatedTest(TIMES)
    void aSubmissionMeetsTheEndOfWhatItNeeds() throws Exception {
        try (JobEngine engine = runner.engine(EngineSettings.defaults())) {
            Job good = engine.submit("good", command("good"));
            FakeRun goodRun = runner.next();
            Job bad = engine.submit("bad", command("bad"));
            FakeRun badRun = runner.next();
            List<Job> next = new CopyOnWriteArrayList<>();

            together(List.of(
                    action(goodRun::complete),
                    action(badRun::fail),
                    () -> next.add(engine.submit(JobRequest.of("a", command("a")).withDependencies(good))),
                    () -> next.add(engine.submit(JobRequest.of("b", command("b")).withDependencies(good, bad)))));

            runner.next().complete();
            for (Job job : next) {
                assertThat(job.await().state()).isEqualTo(
                        job.await().name().equals("a") ? JobState.COMPLETED : JobState.CANCELLED);
            }
            assertThat(runner.hasStartedMore()).isFalse();
        }
    }

    @RepeatedTest(TIMES)
    void theLastTwoThatAreNeededCompleteTogether() throws Exception {
        try (JobEngine engine = runner.engine(EngineSettings.defaults())) {
            Job one = engine.submit("one", command("one"));
            Job two = engine.submit("two", command("two"));
            Job next = engine.submit(JobRequest.of("next", command("next")).withDependencies(one, two));

            together(List.of(action(runner.next()::complete), action(runner.next()::complete)));

            runner.next().complete();
            assertThat(next.await().state()).isEqualTo(JobState.COMPLETED);
            assertThat(runner.tasks()).hasSize(3);
        }
    }

    /** The first reason stays, and the job ends once. */
    @RepeatedTest(TIMES)
    void stopMeetsTheFailureOfWhatIsNeeded() throws Exception {
        List<JobState> reported = new CopyOnWriteArrayList<>();
        try (JobEngine engine = runner.engine(EngineSettings.defaults())) {
            Job first = engine.submit("first", command("first"));
            Job next = engine.submit(JobRequest.of("next", command("next")).withDependencies(first));
            engine.addListener(job -> {
                if (job.id().equals(next.id()) && job.state().isFinished()) {
                    reported.add(job.state());
                }
            });
            FakeRun run = runner.next();

            together(List.of(action(run::fail), action(next::stop), next::await));

            assertThat(next.snapshot().stopReason().orElseThrow())
                    .isIn(StopReason.REQUESTED, StopReason.DEPENDENCY);
        }
        assertThat(reported).containsExactly(JobState.CANCELLED);
    }

    @RepeatedTest(TIMES)
    void closeMeetsTheEndOfWhatIsNeeded() throws Exception {
        JobEngine engine = runner.engine(EngineSettings.defaults());
        Job first = engine.submit("first", command("first"));
        Job next = engine.submit(JobRequest.of("next", command("next")).withDependencies(first));
        FakeRun run = runner.next();

        together(List.of(action(run::complete), action(engine::close)));

        assertThat(next.snapshot().stopReason()).contains(StopReason.ENGINE_CLOSED);
        assertThat(runner.running()).isZero();
    }

    /** The failure is either first, and the stop finds the pause, or second, and there is no pause. */
    @RepeatedTest(TIMES)
    void stopMeetsAFailure() throws Exception {
        try (JobEngine engine = runner.engine(EngineSettings.defaults(), new FakeTimers())) {
            Job job = engine.submit(JobRequest.of("film", command("film")).withRetries(1, Duration.ZERO));
            FakeRun run = runner.next().keepGoingWhenStopped();

            together(List.of(action(run::fail), action(job::stop), job::await));

            assertThat(job.snapshot().state()).isIn(JobState.CANCELLED, JobState.FAILED);
        }
        assertThat(runner.running()).isZero();
    }

    @RepeatedTest(TIMES)
    void theTimeLimitMeetsStopAndTheEnd() throws Exception {
        FakeTimers timers = new FakeTimers();
        try (JobEngine engine = runner.engine(EngineSettings.defaults(), timers)) {
            Job job = engine.submit(JobRequest.of("film", command("film")).withTimeLimit(Duration.ofHours(1)));
            FakeRun run = runner.next();

            together(List.of(action(timers.last()::fire), action(job::stop), action(run::complete), job::await));

            assertThat(run.stops()).isLessThanOrEqualTo(1);
            assertThat(job.snapshot().stopReason().isPresent())
                    .isEqualTo(job.snapshot().state() == JobState.STOPPED);
        }
    }

    @RepeatedTest(TIMES)
    void stopAllMeetsTheEnd() throws Exception {
        try (JobEngine engine = runner.engine(EngineSettings.defaults().withMaxRunning(1))) {
            Job running = engine.submit("first", command("first"));
            List<Job> queued = List.of(
                    engine.submit("second", command("second")), engine.submit("third", command("third")));
            FakeRun first = runner.next();

            together(List.of(action(first::complete), action(engine::stopAll), action(engine::stopAll)));

            assertThat(running.await().state()).isIn(JobState.COMPLETED, JobState.STOPPED);
            for (Job job : queued) {
                assertThat(job.await().state()).isIn(JobState.CANCELLED, JobState.STOPPED);
            }
            // The second can only have started when the first ended before the stop.
            boolean endedFirst = running.snapshot().state() == JobState.COMPLETED;
            assertThat(runner.tasks()).hasSizeBetween(1, endedFirst ? 2 : 1);
        }
        assertThat(runner.running()).isZero();
    }

    @RepeatedTest(TIMES)
    void closeMeetsSubmitAndClose() throws Exception {
        JobEngine engine = runner.engine(EngineSettings.defaults());
        ConcurrentLinkedQueue<Job> accepted = new ConcurrentLinkedQueue<>();
        Runnable submit = () -> {
            try {
                accepted.add(engine.submit("film", command("film")));
            } catch (IllegalStateException e) {
                assertThat(e).hasMessageContaining("closed");
            }
        };

        together(List.of(
                action(submit), action(submit), action(submit), action(engine::close), action(submit),
                action(engine::close)));

        assertThat(accepted).allMatch(job -> job.snapshot().state().isFinished());
        assertThat(runner.running()).isZero();
        assertThat(engine.snapshots()).hasSize(accepted.size());
    }

    /** Whoever sees that a job has ended must also see that the next one has its turn. */
    @RepeatedTest(TIMES)
    void theNextJobRunsAsSoonAsTheEndIsVisible() throws Exception {
        try (JobEngine engine = runner.engine(EngineSettings.defaults().withMaxRunning(1))) {
            List<Job> jobs = IntStream.range(0, 21).mapToObj(i -> engine.submit("film", command("film"))).toList();
            Callable<?> watch = () -> {
                for (int i = 0; i < jobs.size() - 1; i++) {
                    while (!jobs.get(i).snapshot().state().isFinished()) {
                        Thread.onSpinWait();
                    }
                    assertThat(jobs.get(i + 1).snapshot().state()).isNotEqualTo(JobState.QUEUED);
                }
                return null;
            };
            Callable<?> complete = () -> {
                for (int i = 0; i < jobs.size() - 1; i++) {
                    runner.next().complete();
                }
                return null;
            };

            together(List.of(watch, watch, watch, complete));
        }
    }

    /** Success criterion SC-002. */
    @Test
    void runsAThousandJobsFromManyThreads() throws Exception {
        int threads = 10;
        int jobsPerThread = 100;
        ConcurrentLinkedQueue<Job> jobs = new ConcurrentLinkedQueue<>();
        AtomicBoolean allEnded = new AtomicBoolean();
        try (JobEngine engine = runner.engine(EngineSettings.defaults().withMaxRunning(3).withKeptFinished(50))) {
            Thread completer = Thread.ofVirtual().start(() -> {
                try {
                    for (int i = 0; i < threads * jobsPerThread; i++) {
                        runner.next().complete();
                    }
                    allEnded.set(true);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            Runnable submitMany = () -> IntStream.range(0, jobsPerThread)
                    .forEach(i -> jobs.add(engine.submit("film", command("film"))));

            together(IntStream.range(0, threads).<Callable<?>>mapToObj(i -> action(submitMany)).toList());

            for (Job job : jobs) {
                assertThat(job.await().state()).isEqualTo(JobState.COMPLETED);
            }
            completer.join();
            assertThat(engine.snapshots()).hasSize(50);
        }
        assertThat(allEnded).isTrue();
        assertThat(jobs).extracting(Job::id).doesNotHaveDuplicates().hasSize(1000);
        assertThat(runner.mostRunning()).isBetween(1, 3);
        assertThat(runner.tasks()).hasSize(1000);
    }
}
