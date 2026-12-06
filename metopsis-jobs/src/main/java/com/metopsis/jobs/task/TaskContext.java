package com.metopsis.jobs.task;

import com.metopsis.jobs.JobId;
import com.metopsis.jobs.JobProgress;
import java.util.Map;
import java.util.Optional;

/**
 * What a running task can see and do.
 *
 * <p>Cancellation, timeouts and worker shutdown interrupt the task's thread. Blocking calls (such
 * as {@code FFmpeg.run}) react by stopping their work and throwing {@link InterruptedException};
 * CPU-bound handlers should check {@link Thread#interrupted()} periodically.
 */
public interface TaskContext {

  JobId jobId();

  /** 1 for the first attempt. */
  int attempt();

  Optional<String> group();

  Map<String, String> labels();

  /** Report progress; cheap to call often, the engine throttles what it publishes. */
  void reportProgress(JobProgress progress);
}
