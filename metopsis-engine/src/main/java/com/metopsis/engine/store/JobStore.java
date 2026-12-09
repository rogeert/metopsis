package com.metopsis.engine.store;

import com.metopsis.engine.Job;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobQuery;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Where jobs live. The engine is written against this SPI only, so the same engine runs:
 *
 * <ul>
 *   <li>in one JVM with {@link InMemoryJobStore};
 *   <li>in one JVM surviving restarts, with a persistent store;
 *   <li>on many workers sharing one persistent store: workers claim jobs atomically with a lease,
 *       renew it while working, and jobs whose lease expires are recovered by any worker.
 * </ul>
 *
 * <p>Contract: every write is a compare-and-set on {@link Job#version()}. Implementations backed by
 * SQL map {@link #compareAndSet} to {@code UPDATE ... WHERE id = ? AND version = ?} and {@link
 * #claim} to {@code SELECT ... FOR UPDATE SKIP LOCKED} (or an equivalent conditional update).
 * Payloads must be persisted with a codec that round-trips the payload records.
 *
 * <p>Every successful write is published to {@link #subscribe subscribers} — from whichever worker
 * made it — so job events and UIs see the whole cluster. SQL stores implement this with LISTEN/NOTIFY
 * (PostgreSQL), a change-data-capture feed, or polling on {@code version}.
 */
public interface JobStore {

  /** Inserts a batch atomically. Fails if any id already exists. */
  void insertAll(List<Job> jobs);

  Optional<Job> find(JobId id);

  /** Matching jobs, newest first (creation time, then id, descending), at most {@link JobQuery#limit()}. */
  List<Job> query(JobQuery query);

  /**
   * Replaces {@code expected} with {@code replacement} if the stored version still equals {@code
   * expected.version()}.
   *
   * @return false if someone else changed the job first
   */
  boolean compareAndSet(Job expected, Job replacement);

  /**
   * Atomically picks the claimable job with the highest effective priority (ties: longest queued)
   * in one of {@link ClaimRequest#pools()} and marks it RUNNING for the worker.
   */
  Optional<Job> claim(ClaimRequest request);

  /** Jobs that declared {@code id} as a dependency. */
  List<Job> dependentsOf(JobId id);

  /** RUNNING jobs whose lease ended before {@code now}. */
  List<Job> expiredLeases(Instant now);

  /**
   * Deletes finished (terminal) jobs whose {@code finishedAt} is before {@code cutoff}, at most
   * {@code limit}, oldest first. A job is kept while any unfinished job depends on it: deleting it
   * would leave the dependent WAITING forever. Their persisted logs go with them.
   *
   * @return how many jobs were deleted
   */
  int deleteFinishedBefore(Instant cutoff, int limit);

  /**
   * Registers for every successful write. Close the returned handle to unsubscribe.
   */
  AutoCloseable subscribe(JobChangeListener listener);
}
