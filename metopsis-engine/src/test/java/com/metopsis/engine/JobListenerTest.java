package com.metopsis.engine;

import static com.metopsis.engine.FakeRunner.command;
import static com.metopsis.engine.FakeRunner.progress;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.tuple;

import com.metopsis.core.Progress;
import com.metopsis.core.RunResult.Ending;
import com.metopsis.engine.FakeRunner.FakeRun;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(60)
class JobListenerTest {

    private static final EngineSettings ONE_AT_ONCE = EngineSettings.defaults().withMaxRunning(1);

    /** Gives up on a listener almost at once. */
    private static final ListenerLimits IMPATIENT =
            new ListenerLimits(3, Duration.ofMillis(500), Duration.ofMillis(300));

    private final FakeRunner runner = new FakeRunner();
    private final List<JobSnapshot> received = new CopyOnWriteArrayList<>();
    private JobEngine engine = runner.engine(ONE_AT_ONCE);

    @AfterEach
    void close() {
        runner.endAll();
        engine.close();
    }

    private Job submit(String name) {
        return engine.submit(name, command(name));
    }

    private static void awaitQuietly(CountDownLatch latch) {
        Uninterrupted.run(latch::await);
    }

    private List<JobState> statesOf(Job job) {
        return received.stream()
                .filter(snapshot -> snapshot.id().equals(job.id()))
                .map(JobSnapshot::state)
                .distinct()
                .toList();
    }

    /** A listener that is stuck in its first call until the test lets it go. */
    private final class Stuck implements JobListener {
        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        @Override
        public void changed(JobSnapshot job) {
            received.add(job);
            entered.countDown();
            awaitQuietly(release);
        }
    }

    @Test
    void reportsEveryChangeOfAllJobsInOrder() throws InterruptedException {
        engine.addListener(received::add);
        Job first = submit("first");
        FakeRun run = runner.next();
        Job second = submit("second");
        run.report(3);
        run.complete();
        first.await();
        runner.next();
        second.stop();
        engine.close();

        assertThat(received)
                .filteredOn(job -> job.progress().isEmpty() || job.state().isFinished())
                .extracting(JobSnapshot::id, JobSnapshot::state)
                .containsExactly(
                        tuple(first.id(), JobState.QUEUED),
                        tuple(first.id(), JobState.RUNNING),
                        tuple(second.id(), JobState.QUEUED),
                        tuple(first.id(), JobState.COMPLETED),
                        tuple(second.id(), JobState.RUNNING),
                        tuple(second.id(), JobState.STOPPING),
                        tuple(second.id(), JobState.STOPPED));
        assertThat(received).last().isEqualTo(second.snapshot());
    }

    @Test
    void aSlowListenerMissesOnlyOldProgress() throws InterruptedException {
        Stuck slow = new Stuck();
        engine.addListener(slow);
        Job job = submit("film");
        FakeRun run = runner.next().keepGoingWhenStopped();
        awaitQuietly(slow.entered);

        run.report(1);
        run.report(2);
        job.stop();
        run.report(3);
        run.report(4);
        run.end(Ending.STOPPED);
        job.await();
        slow.release.countDown();
        engine.close();

        assertThat(received)
                .extracting(JobSnapshot::state, snapshot -> snapshot.progress().map(Progress::time).orElse(null))
                .containsExactly(
                        tuple(JobState.QUEUED, null),
                        tuple(JobState.RUNNING, null),
                        tuple(JobState.RUNNING, progress(2).time()),
                        tuple(JobState.STOPPING, progress(2).time()),
                        tuple(JobState.STOPPING, progress(4).time()),
                        tuple(JobState.STOPPED, progress(9).time()));
    }

    @Test
    void aStuckListenerDoesNotHoldUpJobsOrOtherListeners() throws InterruptedException {
        Stuck stuck = new Stuck();
        CountDownLatch otherSawTheEnd = new CountDownLatch(1);
        engine.addListener(stuck);
        engine.addListener(job -> {
            if (job.state() == JobState.COMPLETED) {
                otherSawTheEnd.countDown();
            }
        });
        Job job = submit("film");
        awaitQuietly(stuck.entered);

        runner.next().complete();

        assertThat(job.await().state()).isEqualTo(JobState.COMPLETED);
        assertThat(otherSawTheEnd.await(20, TimeUnit.SECONDS)).isTrue();
        stuck.release.countDown();
    }

    @Test
    void goesOnAfterAnExceptionAndLogsOnlyTheFirst() throws InterruptedException {
        engine.addListener(job -> {
            received.add(job);
            Thread.currentThread().interrupt();
            throw new AssertionError("a test problem, not a real one");
        });

        String log = CapturedLog.of(() -> {
            Job job = submit("film");
            runner.next().complete();
            job.await();
            engine.close();
        });

        assertThat(received)
                .extracting(JobSnapshot::state)
                .containsExactly(JobState.QUEUED, JobState.RUNNING, JobState.COMPLETED);
        assertThat(log).containsOnlyOnce("a test problem").contains("still gets the next changes");
    }

    /** Finding of the specification review: many changes at once are no reason to remove a listener that works. */
    @Test
    void keepsAHealthyListenerWhenVeryManyJobsAreStopped() {
        engine.addListener(received::add);
        List<Job> jobs = IntStream.range(0, 2000).mapToObj(i -> submit("film")).toList();

        engine.stopAll();
        engine.close();

        assertThat(received).filteredOn(job -> job.state().isFinished()).hasSize(jobs.size());
    }

    @Test
    void removesAListenerThatIsStuck() throws InterruptedException {
        engine = new JobEngine(runner, new FakeTimers(), ONE_AT_ONCE, IMPATIENT);
        Stuck stuck = new Stuck();
        engine.addListener(stuck);
        submit("first");
        awaitQuietly(stuck.entered);
        List<Job> jobs = IntStream.range(0, 10).mapToObj(i -> submit("film")).toList();
        assertThatIllegalArgumentException().isThrownBy(() -> engine.addListener(stuck));

        TimeUnit.MILLISECONDS.sleep(600);
        String log = CapturedLog.of(() -> jobs.getFirst().stop());
        stuck.release.countDown();

        assertThat(log).contains("was removed", "Move slow work out of the listener");
        engine.removeListener(stuck);
        assertThatIllegalArgumentException().isThrownBy(() -> engine.removeListener(stuck));
        engine.close();
        assertThat(received).hasSize(1);
    }

    @Test
    void canAddAListenerAgainAfterItWasStuck() throws InterruptedException {
        engine = new JobEngine(runner, new FakeTimers(), ONE_AT_ONCE, IMPATIENT);
        Stuck stuck = new Stuck();
        engine.addListener(stuck);
        submit("first");
        awaitQuietly(stuck.entered);
        IntStream.range(0, 10).forEach(i -> submit("film"));
        TimeUnit.MILLISECONDS.sleep(600);
        submit("last");
        stuck.release.countDown();

        engine.addListener(stuck);
        Job job = submit("later");
        engine.close();

        assertThat(statesOf(job)).containsExactly(JobState.QUEUED, JobState.CANCELLED);
    }

    @Test
    void deliversNothingAfterRemoving() throws InterruptedException {
        Stuck stuck = new Stuck();
        engine.addListener(stuck);
        submit("first");
        awaitQuietly(stuck.entered);
        submit("second");

        engine.removeListener(stuck);
        stuck.release.countDown();
        engine.close();
        TimeUnit.MILLISECONDS.sleep(100);

        assertThat(received).hasSize(1);
    }

    @Test
    void explainsWrongUseOfListeners() {
        JobListener listener = received::add;
        engine.addListener(listener);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> engine.addListener(listener))
                .withMessageContaining("already added");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> engine.removeListener(received::add))
                .withMessageContaining("Keep the object that you add");
        engine.close();
        assertThatIllegalStateException()
                .isThrownBy(() -> engine.addListener(job -> {}))
                .withMessageContaining("engine is closed");
    }

    @Test
    void aListenerCanUseTheEngine() throws InterruptedException {
        CompletableFuture<JobSnapshot> second = new CompletableFuture<>();
        engine.addListener(job -> {
            if (job.name().equals("first") && job.state() == JobState.RUNNING) {
                engine.find(job.id()).orElseThrow().stop();
                Job next = submit("second");
                next.stop();
                Uninterrupted.run(() -> second.complete(next.await()));
            }
        });

        submit("first");

        assertThat(second.join().state().isFinished()).isTrue();
    }

    @Test
    void closingGivesUpOnAStuckListener() throws InterruptedException {
        engine = new JobEngine(runner, new FakeTimers(), ONE_AT_ONCE, IMPATIENT);
        Stuck stuck = new Stuck();
        engine.addListener(stuck);
        submit("film");
        awaitQuietly(stuck.entered);

        String log = CapturedLog.of(engine::close);
        stuck.release.countDown();
        TimeUnit.MILLISECONDS.sleep(100);

        assertThat(log).contains("closed before the job listener");
        assertThat(received).hasSize(1);
    }

    @Test
    void closingWaitsForTheLastChanges() throws Exception {
        Stuck slow = new Stuck();
        engine.addListener(slow);
        Job job = submit("film");
        awaitQuietly(slow.entered);

        CompletableFuture<Void> closed = CompletableFuture.runAsync(engine::close);
        job.await();
        assertThatExceptionOfType(TimeoutException.class).isThrownBy(() -> closed.get(200, TimeUnit.MILLISECONDS));
        slow.release.countDown();
        closed.get(20, TimeUnit.SECONDS);

        assertThat(statesOf(job))
                .containsExactly(JobState.QUEUED, JobState.RUNNING, JobState.STOPPING, JobState.STOPPED);
    }

    /** With the usual limits, waiting for a listener that waits itself would take 5 seconds each time. */
    @RepeatedTest(100)
    @Timeout(4)
    void listenersAndOthersCanCloseTogether() throws Exception {
        for (int i = 0; i < 2; i++) {
            engine.addListener(job -> {
                if (job.name().equals("queued")) {
                    engine.close();
                }
            });
        }
        engine.addListener(received::add);
        Job job = submit("film");
        Job queued = submit("queued");

        engine.close();

        assertThat(statesOf(job)).endsWith(JobState.STOPPED);
        assertThat(statesOf(queued)).endsWith(JobState.CANCELLED);
    }

    /** Finding of the specification review: the last changes must not get lost when a listener was first to close. */
    @RepeatedTest(100)
    void aListenerThatClosesStillGetsTheLastChanges() throws InterruptedException {
        CountDownLatch closedByListener = new CountDownLatch(1);
        engine.addListener(job -> {
            received.add(job);
            if (job.state() == JobState.RUNNING) {
                engine.close();
                closedByListener.countDown();
            }
        });
        Job job = submit("film");
        awaitQuietly(closedByListener);

        engine.close();

        assertThat(statesOf(job))
                .containsExactly(JobState.QUEUED, JobState.RUNNING, JobState.STOPPING, JobState.STOPPED);
    }

    @Test
    void hasTheLimitsOfTheSpecification() {
        assertThat(ListenerLimits.DEFAULTS)
                .isEqualTo(new ListenerLimits(1000, Duration.ofSeconds(10), Duration.ofSeconds(5)));
    }

    @Test
    void keepsTheLatestProgressOfEachJob() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults());
        Stuck slow = new Stuck();
        engine.addListener(slow);
        Job first = submit("first");
        Job second = submit("second");
        FakeRun firstRun = runner.next("first");
        FakeRun secondRun = runner.next("second");
        awaitQuietly(slow.entered);

        firstRun.report(1);
        secondRun.report(2);
        firstRun.report(3);
        secondRun.report(4);
        slow.release.countDown();
        engine.close();

        assertThat(received)
                .filteredOn(job -> job.state() == JobState.RUNNING && job.progress().isPresent())
                .extracting(JobSnapshot::id, job -> job.progress().orElseThrow())
                .containsExactly(tuple(first.id(), progress(3)), tuple(second.id(), progress(4)));
    }

    @Test
    void keepsAListenerThatIsSlowWhileFewChangesWait() throws InterruptedException {
        engine = new JobEngine(runner, new FakeTimers(), ONE_AT_ONCE, IMPATIENT);
        Stuck slow = new Stuck();
        engine.addListener(slow);
        Job job = submit("film");
        awaitQuietly(slow.entered);
        TimeUnit.MILLISECONDS.sleep(600);

        job.stop();
        slow.release.countDown();
        job.await();
        engine.close();

        assertThat(statesOf(job)).endsWith(JobState.STOPPED);
    }

    /** Finding of the code review: closing can take longer than a call normally may. */
    @Test
    void doesNotTakeAListenerThatClosesForAStuckOne() throws InterruptedException {
        engine = new JobEngine(runner, new FakeTimers(), ONE_AT_ONCE, IMPATIENT);
        CountDownLatch closing = new CountDownLatch(1);
        CountDownLatch gotTheEnd = new CountDownLatch(1);
        engine.addListener(job -> {
            received.add(job);
            if (job.name().equals("last") && job.state() == JobState.QUEUED) {
                closing.countDown();
                engine.close();
            }
            if (job.state() == JobState.STOPPED) {
                gotTheEnd.countDown();
            }
        });
        Job running = submit("film");
        FakeRun run = runner.next().keepGoingWhenStopped();
        IntStream.range(0, 10).forEach(i -> submit("queued"));
        Job last = submit("last");
        awaitQuietly(closing);
        TimeUnit.MILLISECONDS.sleep(600);

        run.end(Ending.STOPPED);

        assertThat(gotTheEnd.await(20, TimeUnit.SECONDS)).isTrue();
        assertThat(statesOf(running)).endsWith(JobState.STOPPED);
        assertThat(statesOf(last)).endsWith(JobState.CANCELLED);
    }

    /** Finding of the code review: a warning about a stuck listener must not wait for a lock that it holds. */
    @Test
    void theNameOfAStuckListenerCannotBlockTheEngine() throws Exception {
        engine = new JobEngine(runner, new FakeTimers(), ONE_AT_ONCE, IMPATIENT);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        engine.addListener(new JobListener() {
            @Override
            public synchronized void changed(JobSnapshot job) {
                entered.countDown();
                awaitQuietly(release);
            }

            @Override
            public synchronized String toString() {
                return "never reached";
            }
        });
        submit("first");
        awaitQuietly(entered);
        TimeUnit.MILLISECONDS.sleep(600);

        CompletableFuture<Void> using = CompletableFuture.runAsync(() -> {
            IntStream.range(0, 10).forEach(i -> submit("film"));
            engine.close();
        });

        try {
            using.get(20, TimeUnit.SECONDS);
        } finally {
            release.countDown();
        }
    }

    @Test
    void waitsForAllListenersTogetherNotOneAfterAnother() {
        ListenerLimits limits = new ListenerLimits(3, Duration.ofSeconds(10), Duration.ofSeconds(1));
        engine = new JobEngine(runner, new FakeTimers(), ONE_AT_ONCE, limits);
        List<Stuck> stuck = IntStream.range(0, 5).mapToObj(i -> new Stuck()).toList();
        stuck.forEach(engine::addListener);
        submit("film");
        stuck.forEach(listener -> awaitQuietly(listener.entered));

        long start = System.nanoTime();
        engine.close();
        Duration took = Duration.ofNanos(System.nanoTime() - start);
        stuck.forEach(listener -> listener.release.countDown());

        assertThat(took).isBetween(Duration.ofMillis(900), Duration.ofSeconds(3));
    }

    @Test
    void anInterruptDoesNotCutOffTheLastChanges() {
        Stuck slow = new Stuck();
        engine.addListener(slow);
        Job job = submit("film");
        awaitQuietly(slow.entered);
        CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS).execute(slow.release::countDown);

        Thread.currentThread().interrupt();
        engine.close();

        assertThat(Thread.interrupted()).isTrue();
        assertThat(statesOf(job)).endsWith(JobState.STOPPED);
    }

    /** The queue alone, because the engine can't show the difference: the one that enters last never has to wait. */
    @Test
    void nobodyWaitsForAListenerThatStartsToCloseLater() throws Exception {
        Stuck stuck = new Stuck();
        ListenerQueue queue = new ListenerQueue(stuck, ListenerLimits.DEFAULTS);
        queue.start();
        queue.addState(JobSnapshot.queued(JobId.FIRST, JobRequest.of("film", command("film"))));
        awaitQuietly(stuck.entered);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        CompletableFuture<Void> waiting =
                CompletableFuture.runAsync(() -> Uninterrupted.run(() -> queue.awaitDone(deadline)));
        assertThatExceptionOfType(TimeoutException.class).isThrownBy(() -> waiting.get(200, TimeUnit.MILLISECONDS));

        queue.setInsideClose(true);

        waiting.get(10, TimeUnit.SECONDS);
        stuck.release.countDown();
        queue.drop();
    }
}
