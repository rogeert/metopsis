package com.metopsis.engine;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * An immutable snapshot of a job. State changes are made only through the transition methods
 * below, each of which validates the current status and bumps {@link #version()}; stores use the
 * version for optimistic concurrency, so two workers can never both move a job forward.
 *
 * @param group the submission this job belongs to (e.g. a title id), if any
 * @param attempt attempts started so far
 * @param version incremented on every change
 * @param cancelRequested a cancel was requested while running; the owning worker stops the task
 * @param queuedAt when the job last became runnable; the base for priority aging
 * @param notBefore not claimable before this instant: the scheduled start ({@link JobSpec#startAt()})
 *     or a retry backoff
 * @param worker the worker holding the job while running
 * @param leaseUntil the worker's lease; an expired lease means the worker is presumed dead
 * @param error the last error or the cancel/skip reason
 */
public record Job(
    JobId id,
    Optional<String> group,
    JobSpec spec,
    Set<JobId> dependsOn,
    JobStatus status,
    int attempt,
    long version,
    boolean cancelRequested,
    Instant createdAt,
    Instant updatedAt,
    Optional<Instant> queuedAt,
    Optional<Instant> startedAt,
    Optional<Instant> finishedAt,
    Optional<Instant> notBefore,
    Optional<String> worker,
    Optional<Instant> leaseUntil,
    Optional<String> error,
    Optional<JobProgress> progress) {

  public Job {
    Objects.requireNonNull(id);
    Objects.requireNonNull(group);
    Objects.requireNonNull(spec);
    dependsOn = Set.copyOf(dependsOn);
    Objects.requireNonNull(status);
    Objects.requireNonNull(createdAt);
    Objects.requireNonNull(updatedAt);
    Objects.requireNonNull(queuedAt);
    Objects.requireNonNull(startedAt);
    Objects.requireNonNull(finishedAt);
    Objects.requireNonNull(notBefore);
    Objects.requireNonNull(worker);
    Objects.requireNonNull(leaseUntil);
    Objects.requireNonNull(error);
    Objects.requireNonNull(progress);
  }

  /** A new job: {@link JobStatus#QUEUED} without dependencies, {@link JobStatus#WAITING} with. */
  public static Job create(JobId id, Optional<String> group, JobSpec spec, Set<JobId> dependsOn, Instant now) {
    boolean ready = dependsOn.isEmpty();
    return new Job(
        id, group, spec, dependsOn, ready ? JobStatus.QUEUED : JobStatus.WAITING, 0, 0, false, now, now,
        ready ? Optional.of(now) : Optional.empty(), Optional.empty(), Optional.empty(), ready ? scheduled(spec, now) : Optional.empty(),
        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
  }

  /** The scheduled start, while it is still ahead. */
  private static Optional<Instant> scheduled(JobSpec spec, Instant now) {
    return spec.startAt().filter(at -> at.isAfter(now));
  }

  // ---- transitions -----------------------------------------------------------------------------

  /** WAITING → QUEUED: all dependencies succeeded; claimable at the scheduled start, if one is ahead. */
  public Job queue(Instant now) {
    return edit(now, EnumSet.of(JobStatus.WAITING), d -> {
      d.status = JobStatus.QUEUED;
      d.queuedAt = Optional.of(now);
      d.notBefore = scheduled(spec, now);
    });
  }

  /** QUEUED → RUNNING: claimed by {@code workerId}. */
  public Job start(String workerId, Instant now, Instant leaseUntil) {
    return edit(now, EnumSet.of(JobStatus.QUEUED), d -> {
      d.status = JobStatus.RUNNING;
      d.attempt = attempt + 1;
      d.startedAt = Optional.of(now);
      d.notBefore = Optional.empty();
      d.worker = Optional.of(workerId);
      d.leaseUntil = Optional.of(leaseUntil);
      d.progress = Optional.empty();
    });
  }

  public Job renewLease(Instant now, Instant until) {
    return edit(now, EnumSet.of(JobStatus.RUNNING), d -> d.leaseUntil = Optional.of(until));
  }

  public Job withProgress(Instant now, JobProgress value) {
    return edit(now, EnumSet.of(JobStatus.RUNNING), d -> d.progress = Optional.of(value));
  }

  public Job requestCancel(Instant now) {
    return edit(now, EnumSet.of(JobStatus.RUNNING), d -> d.cancelRequested = true);
  }

  /** RUNNING → SUCCEEDED. */
  public Job succeed(Instant now) {
    return edit(now, EnumSet.of(JobStatus.RUNNING), d -> {
      finish(d, JobStatus.SUCCEEDED, now);
      d.error = Optional.empty();
    });
  }

  /** RUNNING → QUEUED with a backoff: the attempt failed and retries remain. */
  public Job retry(Instant now, String reason, Instant notBefore) {
    return edit(now, EnumSet.of(JobStatus.RUNNING), d -> {
      d.status = JobStatus.QUEUED;
      d.queuedAt = Optional.of(now);
      // a retry never runs before the scheduled start either
      d.notBefore = Optional.of(spec.startAt().filter(notBefore::isBefore).orElse(notBefore));
      d.worker = Optional.empty();
      d.leaseUntil = Optional.empty();
      d.cancelRequested = false;
      d.error = Optional.of(reason);
    });
  }

  /** RUNNING → FAILED: the attempt failed and no retries remain. */
  public Job fail(Instant now, String reason) {
    return edit(now, EnumSet.of(JobStatus.RUNNING), d -> {
      finish(d, JobStatus.FAILED, now);
      d.error = Optional.of(reason);
    });
  }

  /** WAITING/QUEUED/RUNNING → CANCELLED. */
  public Job cancel(Instant now, String reason) {
    return edit(now, EnumSet.of(JobStatus.WAITING, JobStatus.QUEUED, JobStatus.RUNNING), d -> {
      finish(d, JobStatus.CANCELLED, now);
      d.error = Optional.of(reason);
    });
  }

  /** WAITING/QUEUED → SKIPPED: a dependency will never succeed. */
  public Job skip(Instant now, String reason) {
    return edit(now, EnumSet.of(JobStatus.WAITING, JobStatus.QUEUED), d -> {
      finish(d, JobStatus.SKIPPED, now);
      d.error = Optional.of(reason);
    });
  }

  /**
   * RUNNING → QUEUED without consuming an attempt: the worker is shutting down and hands the job
   * back.
   */
  public Job release(Instant now) {
    return edit(now, EnumSet.of(JobStatus.RUNNING), d -> {
      d.status = JobStatus.QUEUED;
      d.attempt = Math.max(0, attempt - 1);
      d.queuedAt = Optional.of(now);
      d.worker = Optional.empty();
      d.leaseUntil = Optional.empty();
      d.progress = Optional.empty();
    });
  }

  // ---- queries ---------------------------------------------------------------------------------

  /** Whether a worker may claim this job now. */
  public boolean isClaimable(Instant now) {
    return status == JobStatus.QUEUED && notBefore.map(nb -> !nb.isAfter(now)).orElse(true);
  }

  /**
   * Priority plus one point per {@code agingStep} spent queued: a low-priority job cannot be starved
   * forever by a steady stream of high-priority ones.
   */
  public long effectivePriority(Instant now, Duration agingStep) {
    if (agingStep.isZero() || queuedAt.isEmpty()) {
      return spec.priority();
    }
    long waited = Math.max(0, Duration.between(queuedAt.get(), now).toMillis());
    return spec.priority() + waited / Math.max(1, agingStep.toMillis());
  }

  public boolean isLeaseExpired(Instant now) {
    return status == JobStatus.RUNNING && leaseUntil.map(now::isAfter).orElse(false);
  }

  public boolean hasAttemptsLeft() {
    return attempt < spec.retry().maxAttempts();
  }

  // ---- mechanics -------------------------------------------------------------------------------

  private static void finish(Draft d, JobStatus status, Instant now) {
    d.status = status;
    d.finishedAt = Optional.of(now);
    d.worker = Optional.empty();
    d.leaseUntil = Optional.empty();
    d.notBefore = Optional.empty();
  }

  private Job edit(Instant now, Set<JobStatus> allowedFrom, Consumer<Draft> change) {
    if (!allowedFrom.contains(status)) {
      throw new IllegalJobTransitionException(id, status, allowedFrom);
    }
    Draft d = new Draft(this);
    change.accept(d);
    return new Job(
        id, group, spec, dependsOn, d.status, d.attempt, version + 1, d.cancelRequested, createdAt, now,
        d.queuedAt, d.startedAt, d.finishedAt, d.notBefore, d.worker, d.leaseUntil, d.error, d.progress);
  }

  /** Mutable working copy used only inside {@link #edit}. */
  private static final class Draft {
    JobStatus status;
    int attempt;
    boolean cancelRequested;
    Optional<Instant> queuedAt;
    Optional<Instant> startedAt;
    Optional<Instant> finishedAt;
    Optional<Instant> notBefore;
    Optional<String> worker;
    Optional<Instant> leaseUntil;
    Optional<String> error;
    Optional<JobProgress> progress;

    Draft(Job j) {
      status = j.status;
      attempt = j.attempt;
      cancelRequested = j.cancelRequested;
      queuedAt = j.queuedAt;
      startedAt = j.startedAt;
      finishedAt = j.finishedAt;
      notBefore = j.notBefore;
      worker = j.worker;
      leaseUntil = j.leaseUntil;
      error = j.error;
      progress = j.progress;
    }
  }
}
