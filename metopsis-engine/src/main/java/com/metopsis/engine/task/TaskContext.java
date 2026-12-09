package com.metopsis.engine.task;

import com.metopsis.core.command.LogLevel;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobProgress;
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

  /**
   * Adds a line to the job's log ({@code JobEngine.log}); persisted when the engine's log filter
   * accepts {@code logger} at {@code level}. Cheap and non-blocking: safe to call from
   * stream-draining threads.
   *
   * @param logger a dotted, logback-style name, e.g. {@code com.metopsis.ffmpeg}
   */
  void log(String logger, LogLevel level, String message);

  /** Logs under {@code com.metopsis.engine.task.<type>} of the job's payload. */
  void log(LogLevel level, String message);
}
