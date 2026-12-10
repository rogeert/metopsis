package com.metopsis.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Every job the engine knows, and the only mutable job state. One lock guards it: a change and its
 * event are published together, so listeners see changes in the order they happened.
 *
 * <p>Finished jobs are kept up to {@code maxFinished}; beyond it the oldest finished are forgotten,
 * except one that an unfinished job depends on (its dependents still need to see it succeeded).
 */
final class JobTable {

  private final ReentrantLock lock = new ReentrantLock();
  private final Map<JobId, Job> jobs = new HashMap<>();
  /** dependency → the jobs that depend on it. */
  private final Map<JobId, Set<JobId>> dependents = new HashMap<>();
  /** Finished jobs, oldest first: the eviction order. */
  private final LinkedHashSet<JobId> finished = new LinkedHashSet<>();
  private final Map<JobId, List<CompletableFuture<Job>>> waiters = new HashMap<>();
  private final int maxFinished;
  private final EventPublisher events;
  private final Consumer<JobId> onEvicted;

  JobTable(int maxFinished, EventPublisher events, Consumer<JobId> onEvicted) {
    this.maxFinished = maxFinished;
    this.events = events;
    this.onEvicted = onEvicted;
  }

  /** Adds new jobs and publishes their {@link JobEvent.Submitted}. */
  void insert(List<Job> created) {
    lock.lock();
    try {
      for (Job job : created) {
        jobs.put(job.id(), job);
        job.dependsOn().forEach(d -> dependents.computeIfAbsent(d, k -> new HashSet<>()).add(job.id()));
        events.publish(new JobEvent.Submitted(job, job.updatedAt()));
      }
    } finally {
      lock.unlock();
    }
  }

  Optional<Job> find(JobId id) {
    lock.lock();
    try {
      return Optional.ofNullable(jobs.get(id));
    } finally {
      lock.unlock();
    }
  }

  List<Job> query(JobQuery query) {
    lock.lock();
    try {
      return jobs.values().stream().filter(query::matches).sorted(JobCursor.NEWEST_FIRST).limit(query.limit()).toList();
    } finally {
      lock.unlock();
    }
  }

  /** The current state of the jobs that depend on {@code id}. */
  List<Job> dependentsOf(JobId id) {
    lock.lock();
    try {
      return dependents.getOrDefault(id, Set.of()).stream().map(jobs::get).filter(j -> j != null).toList();
    } finally {
      lock.unlock();
    }
  }

  List<Job> unfinished() {
    lock.lock();
    try {
      return jobs.values().stream().filter(j -> !j.status().isTerminal()).toList();
    } finally {
      lock.unlock();
    }
  }

  /**
   * Applies {@code change} atomically; it returns empty to leave the job alone and may read other
   * jobs with {@link #find}. Publishes the change's event; completes {@link #whenDone} waiters once
   * the job finishes (outside the lock: their callbacks are not ours to run under it).
   *
   * @return the job after the change, if there was one
   */
  Optional<Job> update(JobId id, Function<Job, Optional<Job>> change) {
    Job after;
    List<CompletableFuture<Job>> done = List.of();
    lock.lock();
    try {
      Job before = jobs.get(id);
      if (before == null) {
        return Optional.empty();
      }
      Optional<Job> next = change.apply(before);
      if (next.isEmpty() || next.get() == before) {
        return next;
      }
      after = next.get();
      jobs.put(id, after);
      JobEvent.fromChange(Optional.of(before), after).ifPresent(events::publish);
      if (after.status().isTerminal()) {
        finished.add(id);
        done = Optional.ofNullable(waiters.remove(id)).orElse(List.of());
        evictOverLimit();
      }
    } finally {
      lock.unlock();
    }
    for (CompletableFuture<Job> waiter : done) {
      waiter.complete(after);
    }
    return Optional.of(after);
  }

  /** Completes with the job once it has finished; fails with {@link UnknownJobException} if unknown. */
  CompletableFuture<Job> whenDone(JobId id) {
    lock.lock();
    try {
      Job job = jobs.get(id);
      if (job == null) {
        return CompletableFuture.failedFuture(new UnknownJobException(id));
      }
      if (job.status().isTerminal()) {
        return CompletableFuture.completedFuture(job);
      }
      CompletableFuture<Job> future = new CompletableFuture<>();
      waiters.computeIfAbsent(id, k -> new ArrayList<>()).add(future);
      return future;
    } finally {
      lock.unlock();
    }
  }

  private void evictOverLimit() {
    Iterator<JobId> oldestFirst = finished.iterator();
    while (finished.size() > maxFinished && oldestFirst.hasNext()) {
      JobId candidate = oldestFirst.next();
      if (isNeededByUnfinished(candidate)) {
        continue;
      }
      oldestFirst.remove();
      forget(candidate);
    }
  }

  private boolean isNeededByUnfinished(JobId id) {
    return dependents.getOrDefault(id, Set.of()).stream()
        .map(jobs::get)
        .anyMatch(d -> d != null && !d.status().isTerminal());
  }

  private void forget(JobId id) {
    Job job = jobs.remove(id);
    dependents.remove(id);
    job.dependsOn().forEach(d -> dependents.computeIfPresent(d, (k, set) -> {
      set.remove(id);
      return set.isEmpty() ? null : set;
    }));
    onEvicted.accept(id);
  }
}
