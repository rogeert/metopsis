package com.metopsis.engine;

import static com.metopsis.engine.FakeRunner.command;
import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.LogLine;
import com.metopsis.engine.FakeRunner.FakeRun;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(60)
class AttemptsTest {

    private final FakeRunner runner = new FakeRunner();
    private final FakeTimers timers = new FakeTimers();
    private JobEngine engine = runner.engine(EngineSettings.defaults().withKeptFinished(0), timers);

    @AfterEach
    void close() {
        runner.endAll();
        engine.close();
    }

    private static List<String> texts(JobAttempt attempt) {
        return attempt.log().orElseThrow().lines().stream().map(LogLine::text).toList();
    }

    private void awaitPause(int number) throws InterruptedException {
        while (timers.all().size() < number) {
            Thread.sleep(1);
        }
    }

    @Test
    void showsALogWhileItGrowsAndAfterTheJobIsDropped() throws InterruptedException {
        Job job = engine.submit("film", command("film"));
        FakeRun run = runner.next();
        assertThat(texts(job.attempts().getFirst())).isEmpty();

        run.write("one");
        assertThat(texts(job.attempts().getFirst())).containsExactly("one");
        assertThat(job.attempts()).extracting(JobAttempt::number).containsExactly(1);

        run.write("two");
        run.complete();
        job.await();
        assertThat(engine.snapshots()).isEmpty();
        assertThat(job.attempts()).hasSize(1);
        assertThat(texts(job.attempts().getFirst())).containsExactly("one", "two");
        assertThat(job.attempts().getFirst().failure()).isEmpty();
    }

    @Test
    void tellsWhyARunWasLost() throws InterruptedException {
        Job job = engine.submit("film", command("film"));
        FakeRun run = runner.next();
        run.write("the last line");
        run.breakDown(new IllegalStateException("broken"));

        JobSnapshot end = job.await();

        assertThat(job.attempts()).hasSize(1);
        assertThat(texts(job.attempts().getFirst())).containsExactly("the last line");
        assertThat(job.attempts().getFirst().failure()).isPresent().isEqualTo(end.failure());
    }

    @Test
    void canBeSavedByAListenerThatHearsOfTheEnd() throws Exception {
        CompletableFuture<List<JobAttempt>> saved = new CompletableFuture<>();
        engine = runner.engine(EngineSettings.defaults(), timers);
        engine.addListener(job -> {
            if (job.state().isFinished()) {
                saved.complete(engine.find(job.id()).orElseThrow().attempts());
            }
        });
        engine.submit("film", command("film"));
        FakeRun run = runner.next();
        run.write("the last line");
        run.fail();

        assertThat(texts(saved.get().getFirst())).containsExactly("the last line");
        assertThat(saved.get().getFirst().failure()).contains(FakeRunner.FAILURE);
    }

    @Test
    void keepsTheLastFive() throws InterruptedException {
        Job job = engine.submit(JobRequest.of("film", command("film")).withRetries(6, Duration.ZERO));
        for (int i = 1; i <= 6; i++) {
            FakeRun run = runner.next();
            run.write("attempt " + i);
            run.fail();
            awaitPause(i);
            timers.last().fire();
        }
        runner.next().write("attempt 7");

        assertThat(job.attempts()).extracting(JobAttempt::number).containsExactly(3, 4, 5, 6, 7);
        assertThat(texts(job.attempts().getFirst())).containsExactly("attempt 3");
        assertThat(texts(job.attempts().getLast())).containsExactly("attempt 7");
        assertThat(job.attempts().getLast().failure()).isEmpty();

        runner.endAll();
        job.await();
        assertThat(job.attempts()).extracting(JobAttempt::number).containsExactly(3, 4, 5, 6, 7);
    }

    @Test
    void hasNoLogIfFFmpegNeverStarted() throws InterruptedException {
        FakeRunner refusing = new FakeRunner(task -> Optional.of(new RunStart.NotStarted(FakeRunner.FAILURE)));
        engine = refusing.engine(EngineSettings.defaults(), timers);
        Job refused = engine.submit("refused", command("refused"));
        refused.await();
        assertThat(refused.attempts()).containsExactly(
                new JobAttempt(1, Optional.empty(), Optional.of(FakeRunner.FAILURE)));

        Job unprepared = engine.submit(JobRequest.of("film", () -> {
            throw new IOException("The server is down.");
        }));
        unprepared.await();
        assertThat(unprepared.attempts()).hasSize(1);
        assertThat(unprepared.attempts().getFirst().log()).isEmpty();
        assertThat(unprepared.attempts().getFirst().failure()).isEqualTo(unprepared.await().failure());
    }

    @Test
    void isEmptyIfNothingWasTried() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults().withMaxRunning(1), timers);
        Job first = engine.submit("first", command("first"));
        Job queued = engine.submit("queued", command("queued"));
        Job waiting = engine.submit(JobRequest.of("waiting", command("waiting")).withDependencies(first));
        assertThat(queued.attempts()).isEmpty();

        queued.stop();
        runner.next().fail();
        waiting.await();

        assertThat(queued.attempts()).isEmpty();
        assertThat(waiting.attempts()).isEmpty();
    }
}
