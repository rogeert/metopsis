package com.metopsis.engine;

import static com.metopsis.engine.FakeRunner.command;
import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.RunResult.Ending;
import com.metopsis.engine.FakeRunner.FakeRun;
import java.io.OutputStream;
import java.io.PrintStream;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.MDC;
import org.slf4j.TestMdc;

/** What people read in the log about their jobs. Closing the engine waits until all of it is written. */
@Timeout(60)
class JobLogTest {

    private static final String ELAPSED = "[0-9.]+ s";

    private final FakeRunner runner = new FakeRunner();
    private final FakeTimers timers = new FakeTimers();
    private final JobEngine engine = runner.engine(EngineSettings.defaults().withMaxRunning(1), timers);

    @AfterEach
    void close() {
        runner.endAll();
        engine.close();
    }

    private static List<String> lines(String log) {
        return log.lines().filter(line -> line.contains(JobLog.class.getSimpleName()))
                .map(line -> line.substring(line.indexOf("] ") + 2).replace(JobLog.class.getName() + " - ", ""))
                .map(line -> line.replaceAll(ELAPSED, "TIME"))
                .toList();
    }

    @Test
    void tellsWhenAJobStartsAndHowItEnds() throws InterruptedException {
        String log = CapturedLog.of(() -> {
            engine.submit("film", command("film"));
            FakeRun film = runner.next();
            film.report(1);
            film.report(2);
            film.complete();
            Job stopped = engine.submit("stopped", command("stopped"));
            runner.next();
            stopped.stop();
            stopped.await();
            engine.submit("lost", command("lost"));
            runner.next().end(Ending.ABORTED);
            engine.close();
        });

        assertThat(lines(log)).containsExactly(
                "INFO Job 1 (film) started, attempt 1.",
                "INFO Job 1 (film) completed after TIME.",
                "INFO Job 2 (stopped) started, attempt 1.",
                "INFO Job 2 (stopped) was stopped after TIME: the program asked for it.",
                "INFO Job 3 (lost) started, attempt 1.",
                "WARN Job 3 (lost) was stopped after TIME, and its output may be unusable: the engine was closed.");
    }

    @Test
    void warnsAboutFailuresWithTheirReason() throws InterruptedException {
        String log = CapturedLog.of(() -> {
            Job job = engine.submit(JobRequest.of("film", command("film")).withRetries(1, Duration.ofMinutes(1)));
            engine.submit(JobRequest.of("after", command("after")).withDependencies(job));
            runner.next().fail();
            while (job.snapshot().failedAttempts() == 0) {
                Thread.sleep(1);
            }
            timers.last().fire();
            runner.next().fail();
            job.await();
            engine.close();
        });

        assertThat(lines(log)).containsExactly(
                "INFO Job 1 (film) started, attempt 1.",
                "WARN Attempt 1 of job 1 (film) failed. It will be tried again. FFmpeg failed.",
                "INFO Job 1 (film) started, attempt 2.",
                "WARN Job 1 (film) failed. FFmpeg failed.",
                "INFO Job 2 (after) was cancelled: job 1 (film) didn't complete.");
        assertThat(log).contains("Try something else.");
    }

    /** The values of whoever submits a job don't belong to it: it may only start much later, or another starts. */
    @Test
    void marksEverythingThatIsLoggedForAJob() throws InterruptedException {
        List<Map<String, String>> seen = new CopyOnWriteArrayList<>();
        try (TestMdc _ = TestMdc.inherited()) {
            MDC.put("request", "7");
            engine.addListener(job -> {
                if (job.state().isFinished()) {
                    seen.add(MDC.getCopyOfContextMap());
                }
            });
            engine.submit("ready", command("ready"));
            engine.submit(JobRequest.of("later", () -> {
                seen.add(MDC.getCopyOfContextMap());
                return command("later");
            }));
            runner.next().complete();
            runner.next().complete();
            engine.find(new JobId(2)).orElseThrow().await();
            assertThat(MDC.getCopyOfContextMap()).containsOnly(Map.entry("request", "7"));
            engine.close();
        }

        Map<String, String> first = Map.of("metopsis.job", "1");
        Map<String, String> second = Map.of("metopsis.job", "2");
        assertThat(runner.logContexts()).containsExactlyInAnyOrder(first, first, second, second);
        assertThat(seen).containsExactlyInAnyOrder(first, second, second);
    }

    @Test
    void jobsRunEvenIfTheyCantBeMarked() throws InterruptedException {
        List<JobState> seen = new CopyOnWriteArrayList<>();
        try (TestMdc _ = TestMdc.broken()) {
            engine.addListener(job -> seen.add(job.state()));
            Job job = engine.submit(JobRequest.of("film", () -> command("film")));
            runner.next().complete();

            assertThat(job.await().state()).isEqualTo(JobState.COMPLETED);
            engine.close();
        }
        assertThat(seen).containsExactly(JobState.QUEUED, JobState.RUNNING, JobState.COMPLETED);
    }

    /** A console in which somebody selects text does that. */
    @Test
    void aLogThatHangsHoldsUpNobody() throws InterruptedException {
        ListenerLimits impatient = new ListenerLimits(5, Duration.ofMillis(100), Duration.ofMillis(300));
        CountDownLatch hangs = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        PrintStream original = System.err;
        System.setErr(new PrintStream(OutputStream.nullOutputStream()) {
            @Override
            public void write(byte[] bytes, int from, int length) {
                hangs.countDown();
                Uninterrupted.run(goOn::await);
            }
        });
        JobEngine other = new JobEngine(runner, timers, EngineSettings.defaults(), impatient);
        try {
            other.submit("film", command("film"));
            assertThat(hangs.await(20, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(150);
            List<Job> jobs = IntStream.range(0, 20).mapToObj(i -> other.submit("film", command("film"))).toList();
            other.close();
            assertThat(jobs).allMatch(job -> job.snapshot().state().isFinished());
        } finally {
            goOn.countDown();
            System.setErr(original);
            other.close();
        }
    }
}
