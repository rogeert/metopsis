package com.metopsis.engine;

import static com.metopsis.engine.FakeRunner.command;
import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.RunResult.Ending;
import com.metopsis.engine.FakeRunner.FakeRun;
import com.metopsis.engine.FakeTimers.FakeTimer;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(60)
class TimeLimitTest {

    private static final Duration LIMIT = Duration.ofHours(2);

    private final FakeRunner runner = new FakeRunner();
    private final FakeTimers timers = new FakeTimers();
    private final JobEngine engine = runner.engine(EngineSettings.defaults().withMaxRunning(1), timers);

    @AfterEach
    void close() {
        runner.endAll();
        engine.close();
    }

    private Job submit(String name) {
        return engine.submit(JobRequest.of(name, command(name)).withTimeLimit(LIMIT));
    }

    @Test
    void stopsTheJobWhenTheTimeIsUp() throws InterruptedException {
        Job job = submit("film");
        FakeRun run = runner.next().keepGoingWhenStopped();
        assertThat(timers.last().delay()).isEqualTo(LIMIT);

        timers.last().fire();

        assertThat(job.snapshot().state()).isEqualTo(JobState.STOPPING);
        assertThat(job.snapshot().stopReason()).contains(StopReason.TIME_LIMIT);
        assertThat(run.stops()).isEqualTo(1);
        run.end(Ending.STOPPED);
        assertThat(job.await().state()).isEqualTo(JobState.STOPPED);
        assertThat(job.await().stopReason()).contains(StopReason.TIME_LIMIT);
    }

    @Test
    void countsOnlyWhileFFmpegRuns() throws InterruptedException {
        engine.submit("first", command("first"));
        Job job = submit("film");
        assertThat(timers.all()).isEmpty();

        runner.next().complete();
        runner.next();

        assertThat(job.snapshot().state()).isEqualTo(JobState.RUNNING);
        assertThat(timers.all()).hasSize(1);
    }

    @Test
    void theFirstReasonCounts() throws InterruptedException {
        Job stoppedFirst = submit("film");
        FakeRun run = runner.next().keepGoingWhenStopped();
        stoppedFirst.stop();
        timers.last().fire();
        run.end(Ending.STOPPED);
        assertThat(stoppedFirst.await().stopReason()).contains(StopReason.REQUESTED);
        assertThat(run.stops()).isEqualTo(1);

        Job limitFirst = submit("film");
        FakeRun next = runner.next().keepGoingWhenStopped();
        timers.last().fire();
        limitFirst.stop();
        next.end(Ending.STOPPED);
        assertThat(limitFirst.await().stopReason()).contains(StopReason.TIME_LIMIT);
        assertThat(next.stops()).isEqualTo(1);
    }

    /** A timer can come although it was cancelled, if both happen at once. */
    @Test
    void aLateTimerDoesNothing() throws InterruptedException {
        Job job = submit("film");
        FakeRun run = runner.next();
        FakeTimer timer = timers.last();
        run.complete();
        JobSnapshot end = job.await();
        assertThat(timer.isCancelled()).isTrue();
        Job next = engine.submit("next", command("next"));

        timer.fire();

        assertThat(job.snapshot()).isEqualTo(end);
        assertThat(run.stops()).isZero();
        assertThat(next.snapshot().state()).isEqualTo(JobState.RUNNING);
    }

    @Test
    void aLateTimerDoesNotStopTheNextAttempt() throws InterruptedException {
        Job job = engine.submit(
                JobRequest.of("film", command("film")).withTimeLimit(LIMIT).withRetries(1, Duration.ZERO));
        FakeRun first = runner.next();
        FakeTimer limit = timers.last();
        first.fail();
        while (timers.last() == limit) {
            Thread.sleep(1);
        }
        timers.last().fire();
        FakeRun second = runner.next();

        limit.fire();

        assertThat(job.snapshot().state()).isEqualTo(JobState.RUNNING);
        assertThat(second.stops()).isZero();
    }

    @Test
    void realTimersCallOnceAndCanBeCancelled() throws InterruptedException {
        CountDownLatch called = new CountDownLatch(1);
        CountDownLatch never = new CountDownLatch(1);
        try (Timers real = new ThreadTimers()) {
            Timers.Timer cancelled = real.after(Duration.ofMillis(20), never::countDown);
            cancelled.cancel();
            real.after(Duration.ofSeconds(Long.MAX_VALUE), never::countDown);
            real.after(Duration.ofMillis(50), called::countDown);

            assertThat(called.await(20, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(never.getCount()).isEqualTo(1);
    }

    /** Its main method returns while a timer waits for an hour. */
    static final class WaitingProgram {

        private WaitingProgram() {}

        public static void main(String[] args) {
            ChildProgram.endAfterLongestLife();
            new ThreadTimers().after(Duration.ofHours(1), () -> {});
            System.out.println("returned");
        }
    }

    @Test
    void aTimerDoesNotKeepTheProgramRunning(@TempDir Path folder) throws IOException, InterruptedException {
        assertThat(ChildProgram.run(WaitingProgram.class, folder)).contains("returned");
    }
}
