package com.metopsis.cli;

import com.metopsis.api.JobState;
import com.metopsis.api.JobView;
import com.metopsis.client.EventStream;
import com.metopsis.client.MetopsisClient;
import com.metopsis.client.ServerEvent;
import java.io.PrintStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Follows jobs on a server until they all finish ({@code --wait}), printing each transition.
 *
 * <p>Events drive it; a {@code reset} or a quiet minute makes it refetch the jobs it still
 * waits for, so a missed event delays a line, never the result.
 */
final class JobWaiter {

  static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);

  private final MetopsisClient client;
  private final PrintStream log;
  private final Glyphs glyphs;
  /** After this long without events, the jobs are refetched (a safety net, not the mechanism). */
  Duration quiet = Duration.ofSeconds(60);

  /** @param log where transitions go: stdout for tables, stderr when stdout carries JSON/YAML */
  JobWaiter(MetopsisClient client, PrintStream log) {
    this.client = client;
    this.log = log;
    this.glyphs = Glyphs.forStream(log);
  }

  /**
   * Waits until the server has registered the stream. Call it before submitting: the server only
   * sends events to streams that exist when they happen.
   */
  static void awaitConnected(EventStream events) throws InterruptedException {
    long deadline = System.nanoTime() + CONNECT_TIMEOUT.toNanos();
    while (System.nanoTime() < deadline) {
      if (events.next(Duration.ofMillis(200)) instanceof ServerEvent.Connected) {
        return;
      }
    }
    throw new CliProblem(ExitCodes.ENVIRONMENT, "the server's event stream did not connect within " + CONNECT_TIMEOUT.toSeconds() + "s");
  }

  /** @return the final snapshots, in the given order */
  List<JobView> await(EventStream events, List<JobView> jobs) throws InterruptedException {
    Map<String, JobView> latest = new LinkedHashMap<>();
    jobs.forEach(j -> latest.put(j.id(), j));
    refresh(latest); // events from before the stream was read may already be past
    while (!latest.values().stream().allMatch(j -> j.status().isTerminal())) {
      switch (events.next(quiet)) {
        case null -> refresh(latest);
        case ServerEvent.Reset r -> refresh(latest);
        case ServerEvent.Connected c -> {}
        case ServerEvent.Job e -> update(latest, e.event().job());
      }
    }
    return new ArrayList<>(latest.values());
  }

  /** {@code 2 succeeded, 1 failed}. */
  static String summary(List<JobView> jobs) {
    Map<JobState, Long> counts = new EnumMap<>(JobState.class);
    jobs.forEach(j -> counts.merge(j.status(), 1L, Long::sum));
    return counts.entrySet().stream().map(e -> e.getValue() + " " + e.getKey().name().toLowerCase(java.util.Locale.ROOT)).collect(Collectors.joining(", "));
  }

  static boolean allSucceeded(List<JobView> jobs) {
    return jobs.stream().allMatch(j -> j.status() == JobState.SUCCEEDED);
  }

  private void refresh(Map<String, JobView> latest) throws InterruptedException {
    for (JobView j : List.copyOf(latest.values())) {
      if (!j.status().isTerminal()) {
        client.job(j.id()).ifPresent(fresh -> update(latest, fresh));
      }
    }
  }

  private void update(Map<String, JobView> latest, JobView next) {
    JobView previous = latest.get(next.id());
    if (previous == null || next.version() <= previous.version()) {
      return; // another job's event, or older than what we have
    }
    latest.put(next.id(), next);
    String line = transition(previous, next);
    if (line != null) {
      log.println(line);
    }
  }

  private String transition(JobView before, JobView after) {
    String name = after.name();
    return switch (after.status()) {
      case RUNNING ->
          before.status() != JobState.RUNNING || before.attempt() != after.attempt()
              ? glyphs.started() + " " + name + (after.attempt() > 1 ? "  attempt " + after.attempt() + "/" + after.maxAttempts() : "")
              : null;
      case QUEUED ->
          before.status() == JobState.RUNNING ? glyphs.retrying() + " " + name + "  attempt " + before.attempt() + " failed, retrying: " + after.error() : null;
      case SUCCEEDED ->
          glyphs.succeeded() + " " + name + (after.startedAt() != null && after.finishedAt() != null
              ? "  " + Durations.clock(Duration.between(after.startedAt(), after.finishedAt()))
              : "");
      case FAILED -> glyphs.failed() + " " + name + "  " + (after.error() == null ? "failed" : after.error());
      case CANCELLED -> glyphs.cancelled() + " " + name + "  cancelled";
      case SKIPPED -> glyphs.skipped() + " " + name + "  skipped" + (after.error() == null ? "" : ": " + after.error());
      case WAITING -> null;
    };
  }
}
