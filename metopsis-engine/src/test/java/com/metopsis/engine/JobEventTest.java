package com.metopsis.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.metopsis.engine.TestTasks.Sleep;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class JobEventTest {

  private static final Instant T = Instant.parse("2026-12-06T10:00:00Z");

  private static Job created() {
    return Job.create(
        JobId.random(), Optional.empty(),
        JobSpec.of("j", new Sleep("j", Duration.ZERO)).withRetry(RetryPolicy.attempts(2)), Set.of(), T);
  }

  private static Optional<String> type(Job before, Job after) {
    return JobEvent.fromChange(Optional.of(before), after).map(JobEvent::type);
  }

  @Test
  void eachStatusChangeHasItsEvent() {
    Job queued = created();
    Job running = queued.start(T);
    assertEquals(Optional.of("job-submitted"), JobEvent.fromChange(Optional.empty(), queued).map(JobEvent::type));
    assertEquals(Optional.of("job-started"), type(queued, running));
    assertEquals(Optional.of("job-retrying"), type(running, running.retry(T, "x", T.plusSeconds(30))));
    assertEquals(Optional.of("job-succeeded"), type(running, running.succeed(T)));
    assertEquals(Optional.of("job-failed"), type(running, running.abort(T, "stopped")));
    assertEquals(Optional.of("job-cancelled"), type(queued, queued.cancel(T, "cancelled")));
  }

  @Test
  void progressIsAnEventOnlyWhenItMoves() {
    Job running = created().start(T);
    Job progressed = running.withProgress(T, JobProgress.of(10, null));
    assertEquals(Optional.of("job-progress"), type(running, progressed));
    assertEquals(Optional.empty(), type(progressed, progressed.withProgress(T, JobProgress.of(10, null))));
  }
}
