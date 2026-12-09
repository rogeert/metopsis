package com.metopsis.engine.store;

import com.metopsis.engine.JobId;
import com.metopsis.engine.JobLogLine;
import java.util.List;

/**
 * Where job log lines are kept beyond the worker that produced them, so any server can show the
 * log of a finished job. Separate from {@link JobStore}: logs are optional and bulky.
 */
public interface JobLogStore {

  /** Stores lines; idempotent on {@code (job, sequence)}, so a retried batch is harmless. */
  void append(JobId job, List<JobLogLine> lines);

  /** Lines with a sequence greater than {@code after}, oldest first, at most {@code limit}. */
  List<JobLogLine> read(JobId job, long after, int limit);
}
