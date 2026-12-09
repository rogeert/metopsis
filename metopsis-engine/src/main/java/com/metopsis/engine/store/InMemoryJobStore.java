package com.metopsis.engine.store;

import com.metopsis.engine.Job;
import com.metopsis.engine.JobCursor;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobQuery;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A store for a single JVM. Lock-free reads; every write is an atomic per-key compare-and-set, so it
 * follows exactly the same contract as a shared database store. Jobs are lost on restart.
 */
public final class InMemoryJobStore implements JobStore {

  private final Map<JobId, Job> jobs = new ConcurrentHashMap<>();
  private final Map<JobId, Set<JobId>> dependents = new ConcurrentHashMap<>();
  private final List<JobChangeListener> listeners = new CopyOnWriteArrayList<>();

  public InMemoryJobStore() {
    // empty store
  }

  @Override
  public synchronized void insertAll(List<Job> batch) {
    for (Job job : batch) {
      if (jobs.containsKey(job.id())) {
        throw new IllegalArgumentException("Job " + job.id() + " already exists");
      }
    }
    for (Job job : batch) {
      // index first: a dependency finishing right now must already see its dependents
      job.dependsOn().forEach(dep -> dependents.computeIfAbsent(dep, k -> ConcurrentHashMap.newKeySet()).add(job.id()));
      jobs.put(job.id(), job);
      publish(Optional.empty(), job);
    }
  }

  @Override
  public Optional<Job> find(JobId id) {
    return Optional.ofNullable(jobs.get(id));
  }

  @Override
  public List<Job> query(JobQuery query) {
    return jobs.values().stream()
        .filter(query::matches)
        .sorted(JobCursor.NEWEST_FIRST)
        .limit(query.limit())
        .toList();
  }

  @Override
  public boolean compareAndSet(Job expected, Job replacement) {
    if (!expected.id().equals(replacement.id())) {
      throw new IllegalArgumentException("Cannot change a job's id");
    }
    AtomicBoolean swapped = new AtomicBoolean();
    jobs.computeIfPresent(
        expected.id(),
        (id, current) -> {
          if (current.version() != expected.version()) {
            return current;
          }
          swapped.set(true);
          // inside the per-key lock: subscribers see each job's changes in version order
          publish(Optional.of(current), replacement);
          return replacement;
        });
    return swapped.get();
  }

  @Override
  public Optional<Job> claim(ClaimRequest request) {
    Comparator<Job> best =
        Comparator.<Job>comparingLong(j -> j.effectivePriority(request.now(), request.agingStep()))
            .reversed()
            .thenComparing(j -> j.queuedAt().orElse(Instant.MAX));
    while (true) {
      Optional<Job> candidate =
          jobs.values().stream()
              .filter(j -> request.pools().contains(j.spec().pool()))
              .filter(j -> j.isClaimable(request.now()))
              .min(best);
      if (candidate.isEmpty()) {
        return Optional.empty();
      }
      Job job = candidate.get();
      Job claimed = job.start(request.workerId(), request.now(), request.now().plus(request.lease()));
      if (compareAndSet(job, claimed)) {
        return Optional.of(claimed);
      }
      // lost the race for this job: pick again
    }
  }

  @Override
  public List<Job> dependentsOf(JobId id) {
    return dependents.getOrDefault(id, Set.of()).stream().map(jobs::get).filter(java.util.Objects::nonNull).toList();
  }

  @Override
  public List<Job> expiredLeases(Instant now) {
    return jobs.values().stream().filter(j -> j.isLeaseExpired(now)).toList();
  }

  @Override
  public synchronized int deleteFinishedBefore(Instant cutoff, int limit) {
    List<Job> candidates =
        jobs.values().stream()
            .filter(j -> j.status().isTerminal())
            .filter(j -> j.finishedAt().map(at -> at.isBefore(cutoff)).orElse(false))
            .filter(j -> dependents.getOrDefault(j.id(), Set.of()).stream()
                .map(jobs::get)
                .noneMatch(d -> d != null && !d.status().isTerminal()))
            .sorted(Comparator.comparing((Job j) -> j.finishedAt().orElse(Instant.MIN)).thenComparing(Job::id))
            .limit(limit)
            .toList();
    for (Job job : candidates) {
      jobs.remove(job.id());
      dependents.remove(job.id());
      job.dependsOn().forEach(dep -> dependents.computeIfPresent(dep, (k, set) -> {
        set.remove(job.id());
        return set.isEmpty() ? null : set;
      }));
    }
    return candidates.size();
  }

  @Override
  public AutoCloseable subscribe(JobChangeListener listener) {
    listeners.add(listener);
    return () -> listeners.remove(listener);
  }

  private void publish(Optional<Job> before, Job after) {
    for (JobChangeListener l : listeners) {
      l.onChange(before, after);
    }
  }

  /** Number of stored jobs. */
  public int size() {
    return jobs.size();
  }
}
