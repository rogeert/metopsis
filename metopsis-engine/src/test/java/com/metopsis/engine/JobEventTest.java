package com.metopsis.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.metopsis.engine.TestTasks.Sleep;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class JobEventTest {

  private static final Instant T = Instant.parse("2026-12-06T10:00:00Z");

  private static Job created() {
    return Job.create(JobId.random(), Optional.empty(), JobSpec.of("j", new Sleep("j", Duration.ZERO)), Set.of(), T);
  }

  private static List<String> types(Optional<Job> before, Job after) {
    return JobEvent.eventsFor(before, after).stream().map(JobEvent::type).toList();
  }

  @Test
  void aFirstSightingOfAFinishedJobYieldsSubmittedThenItsOutcome() {
    Job running = created().start("w", T, T.plusSeconds(30));
    assertEquals(List.of("job-submitted", "job-succeeded"), types(Optional.empty(), running.succeed(T)));
    assertEquals(List.of("job-submitted", "job-started"), types(Optional.empty(), running));
    assertEquals(List.of("job-submitted", "job-failed"), types(Optional.empty(), running.fail(T, "x")));
  }

  @Test
  void aFirstSightingOfAQueuedJobIsJustSubmitted() {
    assertEquals(List.of("job-submitted"), types(Optional.empty(), created()));
  }

  @Test
  void ordinaryChangesYieldOneEventOrNone() {
    Job queued = created();
    Job running = queued.start("w", T, T.plusSeconds(30));
    assertEquals(List.of("job-started"), types(Optional.of(queued), running));
    assertEquals(List.of(), types(Optional.of(running), running.renewLease(T, T.plusSeconds(60))));
  }
}
