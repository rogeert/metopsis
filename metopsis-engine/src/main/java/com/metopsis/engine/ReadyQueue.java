package com.metopsis.engine;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;

/**
 * Queued jobs waiting for a pool permit, and those waiting for their {@code notBefore}. The
 * dispatcher blocks in {@link #take} until a job is due in a pool with room: woken by a new job, a
 * freed permit, or the next due time, never by polling.
 *
 * <p>The best job is the one with the highest {@link Job#effectivePriority} (priority plus aging),
 * the longest queued on a tie.
 */
final class ReadyQueue {

  private final ReentrantLock lock = new ReentrantLock();
  private final Condition changed = lock.newCondition();
  private final Map<JobId, Job> queued = new HashMap<>();
  private final Clock clock;
  private final Duration agingStep;
  private boolean closed;

  ReadyQueue(Clock clock, Duration agingStep) {
    this.clock = clock;
    this.agingStep = agingStep;
  }

  void offer(Job job) {
    lock.lock();
    try {
      if (!closed) {
        queued.put(job.id(), job);
        changed.signal();
      }
    } finally {
      lock.unlock();
    }
  }

  void remove(JobId id) {
    lock.lock();
    try {
      queued.remove(id);
    } finally {
      lock.unlock();
    }
  }

  /** A permit was freed: a job of a full pool may now be taken. */
  void signal() {
    lock.lock();
    try {
      changed.signal();
    } finally {
      lock.unlock();
    }
  }

  /**
   * Removes and returns the best due job of a pool that has room, waiting for one.
   *
   * @return empty once closed
   */
  Optional<Job> take(Predicate<String> poolHasRoom) throws InterruptedException {
    lock.lock();
    try {
      while (!closed) {
        Instant now = clock.instant();
        Optional<Job> best =
            queued.values().stream()
                .filter(j -> poolHasRoom.test(j.spec().pool()) && j.isRunnable(now))
                .min(bestFirst(now));
        if (best.isPresent()) {
          queued.remove(best.get().id());
          return best;
        }
        Optional<Instant> nextDue =
            queued.values().stream()
                .filter(j -> poolHasRoom.test(j.spec().pool()))
                .flatMap(j -> j.notBefore().stream())
                .min(Comparator.naturalOrder());
        if (nextDue.isPresent()) {
          changed.await(Math.max(1, Duration.between(now, nextDue.get()).toNanos()), TimeUnit.NANOSECONDS);
        } else {
          changed.await();
        }
      }
      return Optional.empty();
    } finally {
      lock.unlock();
    }
  }

  void close() {
    lock.lock();
    try {
      closed = true;
      queued.clear();
      changed.signalAll();
    } finally {
      lock.unlock();
    }
  }

  private Comparator<Job> bestFirst(Instant now) {
    return Comparator.<Job>comparingLong(j -> j.effectivePriority(now, agingStep))
        .reversed()
        .thenComparing(j -> j.queuedAt().orElse(Instant.MAX));
  }
}
