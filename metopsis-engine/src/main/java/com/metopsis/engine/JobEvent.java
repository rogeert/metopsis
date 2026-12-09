package com.metopsis.engine;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Something happened to a job. Every event carries the job snapshot after the change, so a
 * consumer (UI, SSE stream, audit log) never needs to read the store to render it.
 */
public sealed interface JobEvent {

  Job job();

  Instant at();

  default JobId jobId() {
    return job().id();
  }

  /** Stable name for wire formats, e.g. {@code job-started}. */
  default String type() {
    return switch (this) {
      case Submitted e -> "job-submitted";
      case Queued e -> "job-queued";
      case Started e -> "job-started";
      case Progressed e -> "job-progress";
      case Retrying e -> "job-retrying";
      case Succeeded e -> "job-succeeded";
      case Failed e -> "job-failed";
      case Cancelled e -> "job-cancelled";
      case Skipped e -> "job-skipped";
    };
  }

  /**
   * The event a store change represents, if any. Lease renewals and cancel requests are internal
   * bookkeeping and produce none.
   */
  static Optional<JobEvent> fromChange(Optional<Job> before, Job after) {
    Instant at = after.updatedAt();
    if (before.isEmpty()) {
      return Optional.of(new Submitted(after, at));
    }
    Job previous = before.get();
    if (previous.status() == after.status()) {
      boolean progressed = after.status() == JobStatus.RUNNING && !after.progress().equals(previous.progress());
      return progressed ? Optional.of(new Progressed(after, at)) : Optional.empty();
    }
    return switch (after.status()) {
      case WAITING -> Optional.empty();
      case QUEUED ->
          Optional.of(
              previous.status() == JobStatus.RUNNING && after.notBefore().isPresent()
                  ? new Retrying(after, at)
                  : new Queued(after, at));
      case RUNNING -> Optional.of(new Started(after, at));
      case SUCCEEDED -> Optional.of(new Succeeded(after, at));
      case FAILED -> Optional.of(new Failed(after, at));
      case CANCELLED -> Optional.of(new Cancelled(after, at));
      case SKIPPED -> Optional.of(new Skipped(after, at));
    };
  }

  /**
   * All events a store change represents, in order. A change with no {@code before} whose job is
   * already past WAITING/QUEUED (a node that sees a job for the first time after others moved it:
   * coalesced changes, or it joined late) yields {@code Submitted} followed by the event of the
   * job's current status, so a consumer never misses that a fast job started or finished.
   */
  static java.util.List<JobEvent> eventsFor(Optional<Job> before, Job after) {
    Optional<JobEvent> first = fromChange(before, after);
    if (before.isPresent() || after.status() == JobStatus.WAITING || after.status() == JobStatus.QUEUED) {
      return first.map(java.util.List::of).orElse(java.util.List.of());
    }
    Instant at = after.updatedAt();
    JobEvent current =
        switch (after.status()) {
          case RUNNING -> new Started(after, at);
          case SUCCEEDED -> new Succeeded(after, at);
          case FAILED -> new Failed(after, at);
          case CANCELLED -> new Cancelled(after, at);
          case SKIPPED -> new Skipped(after, at);
          case WAITING, QUEUED -> throw new IllegalStateException("handled above");
        };
    return java.util.List.of(first.orElseThrow(), current);
  }

  record Submitted(Job job, Instant at) implements JobEvent {
    public Submitted {
      Objects.requireNonNull(job);
    }
  }

  record Queued(Job job, Instant at) implements JobEvent {}

  record Started(Job job, Instant at) implements JobEvent {}

  record Progressed(Job job, Instant at) implements JobEvent {}

  record Retrying(Job job, Instant at) implements JobEvent {}

  record Succeeded(Job job, Instant at) implements JobEvent {}

  record Failed(Job job, Instant at) implements JobEvent {}

  record Cancelled(Job job, Instant at) implements JobEvent {}

  record Skipped(Job job, Instant at) implements JobEvent {}
}
