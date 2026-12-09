package com.metopsis.engine.store;

import com.metopsis.engine.Job;
import java.util.Optional;

/**
 * Receives every successful write to a {@link JobStore}, from any worker. For one job, changes
 * arrive in version order, never reordered, but a store shared between workers may coalesce:
 * a listener can see version 3 and then version 5 of a job, with {@code before} being the last
 * snapshot it was given. Implementations must return immediately (enqueue and return): stores
 * may call them while holding internal locks.
 */
@FunctionalInterface
public interface JobChangeListener {

  /**
   * @param before the previous snapshot, empty for an insert
   * @param after the new snapshot
   */
  void onChange(Optional<Job> before, Job after);
}
