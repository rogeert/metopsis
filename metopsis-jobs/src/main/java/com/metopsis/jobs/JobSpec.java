package com.metopsis.jobs;

import com.metopsis.jobs.task.TaskPayload;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What a job does and how it is scheduled. Immutable; dependencies between jobs of one submission
 * are declared on {@link JobGraph}.
 *
 * @param name human-readable name
 * @param payload what to run; resolved to a {@link com.metopsis.jobs.task.TaskHandler} by the worker
 * @param priority higher runs first; waiting jobs gain priority over time (aging)
 * @param pool resource pool whose permits bound how many such jobs run at once per worker
 * @param timeout per-attempt wall-clock limit
 * @param labels free-form metadata for filtering and display (title id, user, ...)
 */
public record JobSpec(
    String name,
    TaskPayload payload,
    int priority,
    String pool,
    RetryPolicy retry,
    Optional<Duration> timeout,
    Map<String, String> labels) {

  public static final String DEFAULT_POOL = "default";
  public static final int DEFAULT_PRIORITY = 50;

  public JobSpec {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(payload, "payload");
    Objects.requireNonNull(pool, "pool");
    Objects.requireNonNull(retry, "retry");
    Objects.requireNonNull(timeout, "timeout");
    labels = Map.copyOf(labels);
  }

  public static JobSpec of(String name, TaskPayload payload) {
    return new JobSpec(name, payload, DEFAULT_PRIORITY, DEFAULT_POOL, RetryPolicy.none(), Optional.empty(), Map.of());
  }

  public JobSpec withPriority(int value) {
    return new JobSpec(name, payload, value, pool, retry, timeout, labels);
  }

  public JobSpec withPool(String value) {
    return new JobSpec(name, payload, priority, value, retry, timeout, labels);
  }

  public JobSpec withRetry(RetryPolicy value) {
    return new JobSpec(name, payload, priority, pool, value, timeout, labels);
  }

  public JobSpec withTimeout(Duration value) {
    return new JobSpec(name, payload, priority, pool, retry, Optional.of(value), labels);
  }

  public JobSpec withLabel(String key, String value) {
    Map<String, String> copy = new HashMap<>(labels);
    copy.put(key, value);
    return new JobSpec(name, payload, priority, pool, retry, timeout, copy);
  }

  /** Labels are matched exactly by {@link JobQuery}. */
  public boolean hasLabels(Map<String, String> required) {
    return required.entrySet().stream().allMatch(e -> e.getValue().equals(labels.get(e.getKey())));
  }
}
