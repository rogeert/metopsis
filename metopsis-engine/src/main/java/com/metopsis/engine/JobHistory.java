package com.metopsis.engine;

import com.metopsis.core.command.LogLevel;
import com.metopsis.engine.store.JobLogStore;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What the engine keeps of finished work: how long finished jobs stay in the store, and whether
 * (and which) log lines are persisted beyond this worker's in-memory tail.
 *
 * @param keepFinished finished jobs older than this are purged; empty keeps them forever
 * @param purgeEvery how often the purge runs
 * @param logStore where log lines are persisted; empty keeps logs in the worker's tail only
 * @param logFilter which lines are persisted (the tail keeps everything it has room for)
 */
public record JobHistory(Optional<Duration> keepFinished, Duration purgeEvery, Optional<JobLogStore> logStore, JobLogFilter logFilter) {

  public JobHistory {
    Objects.requireNonNull(keepFinished, "keepFinished");
    Objects.requireNonNull(purgeEvery, "purgeEvery");
    Objects.requireNonNull(logStore, "logStore");
    Objects.requireNonNull(logFilter, "logFilter");
    if (purgeEvery.isZero() || purgeEvery.isNegative()) {
      throw new IllegalArgumentException("purgeEvery must be positive");
    }
    keepFinished.ifPresent(keep -> {
      if (keep.isZero() || keep.isNegative()) {
        throw new IllegalArgumentException("keepFinished must be positive (use an empty Optional to keep forever)");
      }
    });
  }

  /** No retention, no log persistence. */
  public static JobHistory none() {
    return new JobHistory(Optional.empty(), Duration.ofMinutes(10), Optional.empty(), new JobLogFilter(LogLevel.INFO, Map.of()));
  }

  public JobHistory withRetention(Duration keepFinished, Duration purgeEvery) {
    return new JobHistory(Optional.of(keepFinished), purgeEvery, logStore, logFilter);
  }

  public JobHistory withLogs(JobLogStore store, JobLogFilter filter) {
    return new JobHistory(keepFinished, purgeEvery, Optional.of(store), filter);
  }
}
