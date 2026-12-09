package com.metopsis.engine;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Moves waiting jobs on when their dependencies settle: queued once all succeeded, skipped as soon
 * as one never will (failed, cancelled, skipped, or unknown). Skips cascade down the graph.
 */
final class DependencyTracker {

  private final JobTable table;

  DependencyTracker(JobTable table) {
    this.table = table;
  }

  /**
   * Re-evaluates the given waiting jobs and, transitively, what depends on any they skip.
   *
   * @return the jobs it changed, as they were changed: queued or skipped (a skipped job may already
   *     be forgotten by the table)
   */
  List<Job> resolve(List<JobId> waiting, Instant now) {
    List<Job> changed = new ArrayList<>();
    Deque<JobId> pending = new ArrayDeque<>(waiting);
    while (!pending.isEmpty()) {
      JobId id = pending.poll();
      table.update(id, j -> decide(j, now)).ifPresent(j -> {
        changed.add(j);
        if (j.status() == JobStatus.SKIPPED) {
          dependentsOf(j.id()).forEach(pending::add);
        }
      });
    }
    return changed;
  }

  /** After {@code finished} reached a terminal status: re-evaluates its waiting dependents. */
  List<Job> settled(JobId finished, Instant now) {
    return resolve(dependentsOf(finished), now);
  }

  private List<JobId> dependentsOf(JobId id) {
    return table.dependentsOf(id).stream().filter(d -> d.status() == JobStatus.WAITING).map(Job::id).toList();
  }

  /** Runs under the table's lock, so the dependencies it reads cannot change meanwhile. */
  private Optional<Job> decide(Job job, Instant now) {
    if (job.status() != JobStatus.WAITING) {
      return Optional.empty();
    }
    boolean allSucceeded = true;
    Optional<JobId> missing = Optional.empty();
    for (JobId id : job.dependsOn()) {
      Optional<Job> dependency = table.find(id);
      if (dependency.isEmpty()) {
        missing = missing.or(() -> Optional.of(id));
        continue;
      }
      Job d = dependency.get();
      if (d.status().isTerminal() && d.status() != JobStatus.SUCCEEDED) {
        return Optional.of(job.skip(now, "dependency '" + d.spec().name() + "' " + d.status().name().toLowerCase(Locale.ROOT)));
      }
      allSucceeded &= d.status() == JobStatus.SUCCEEDED;
    }
    if (missing.isPresent()) {
      // forgotten (or never existed): it can never succeed, so waiting would be forever
      return Optional.of(job.skip(now, "dependency " + missing.get() + " no longer exists"));
    }
    return allSucceeded ? Optional.of(job.queue(now)) : Optional.empty();
  }
}
