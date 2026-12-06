package com.metopsis.jobs.store;

import com.metopsis.jobs.Job;
import java.util.Optional;

/**
 * Receives every successful write to a {@link JobStore}, from any worker. For one job, changes
 * arrive in version order. Implementations must return immediately (enqueue and return): stores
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
