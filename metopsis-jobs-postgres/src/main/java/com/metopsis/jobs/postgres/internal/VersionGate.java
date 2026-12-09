package com.metopsis.jobs.postgres.internal;

import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Lets a change through only if it is newer than what was already delivered for that job. Local
 * writes and the database feed both report the same change; the gate drops the second one and keeps
 * per-job order whichever arrives first. Delivery happens inside the per-job critical section, so two
 * threads can never deliver one job's versions out of order.
 *
 * <p>Unfinished jobs are remembered as snapshots (the {@code before} of the next change). Finished
 * jobs shrink to an id-to-version entry in a bounded LRU: a late duplicate is still dropped, and
 * memory stays bounded however many jobs pass through.
 */
public final class VersionGate {

  private final Map<JobId, Job> active = new ConcurrentHashMap<>();
  private final Map<JobId, Long> finished;

  public VersionGate(int finishedCapacity) {
    if (finishedCapacity < 1) {
      throw new IllegalArgumentException("finishedCapacity must be >= 1");
    }
    this.finished =
        new LinkedHashMap<>(16, 0.75f, true) {
          @Override
          protected boolean removeEldestEntry(Map.Entry<JobId, Long> eldest) {
            return size() > finishedCapacity;
          }
        };
  }

  /**
   * Delivers {@code job} to {@code sink} (previous snapshot, new snapshot) if it is newer than the
   * last version seen. A job first seen with a version above 0 has no previous snapshot.
   *
   * @return whether it was delivered
   */
  public boolean offer(Job job, BiConsumer<Optional<Job>, Job> sink) {
    boolean[] delivered = new boolean[1];
    active.compute(
        job.id(),
        (id, known) -> {
          Optional<Job> before = Optional.ofNullable(known);
          if (!isNewer(job, known)) {
            return known;
          }
          delivered[0] = true;
          sink.accept(before, job);
          return remember(job);
        });
    return delivered[0];
  }

  /** Records {@code job} as already known, without delivering it. */
  public void seed(Job job) {
    active.compute(job.id(), (id, known) -> isNewer(job, known) ? remember(job) : known);
  }

  private boolean isNewer(Job job, Job known) {
    long seen = known != null ? known.version() : lastFinishedVersion(job.id());
    return job.version() > seen;
  }

  private long lastFinishedVersion(JobId id) {
    synchronized (finished) {
      return finished.getOrDefault(id, -1L);
    }
  }

  /** What to keep in {@code active}: the snapshot while unfinished, nothing once finished. */
  private Job remember(Job job) {
    if (!job.status().isTerminal()) {
      return job;
    }
    synchronized (finished) {
      finished.merge(job.id(), job.version(), Math::max);
    }
    return null;
  }

  /** Jobs currently remembered as unfinished (for tests and diagnostics). */
  public int unfinishedCount() {
    return active.size();
  }
}
