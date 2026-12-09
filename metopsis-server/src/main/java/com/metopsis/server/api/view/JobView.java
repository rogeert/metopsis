package com.metopsis.server.api.view;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A job snapshot.
 *
 * @param group null for jobs submitted outside a group
 * @param attempt the current or last attempt; 0 before the first start
 * @param dependsOn ids of the jobs this one waits for
 * @param cancelRequested a cancel was requested while running; the job stops shortly
 * @param queuedAt null while waiting for dependencies
 * @param startedAt null until the first attempt starts
 * @param finishedAt null until the job is terminal
 * @param notBefore not started before this instant: the scheduled start, once the job is ready,
 *     or a retry's backoff; null when neither is ahead
 * @param startAt the scheduled start, as submitted; null for a job that starts when ready
 * @param worker the worker running (or that last ran) the job; null before the first start
 * @param error the last failure reason; null if none
 * @param progress null until the running task reports progress
 * @param version increases with every change; a newer snapshot always has a higher version
 */
public record JobView(
    String id,
    @Nullable String group,
    String name,
    JobState status,
    int priority,
    String pool,
    Map<String, String> labels,
    int attempt,
    int maxAttempts,
    List<String> dependsOn,
    boolean cancelRequested,
    Instant createdAt,
    Instant updatedAt,
    @Nullable Instant queuedAt,
    @Nullable Instant startedAt,
    @Nullable Instant finishedAt,
    @Nullable Instant notBefore,
    @Nullable Instant startAt,
    @Nullable String worker,
    @Nullable String error,
    @Nullable ProgressView progress,
    TaskView task,
    long version) {

  public JobView {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(pool, "pool");
    labels = Map.copyOf(labels);
    dependsOn = List.copyOf(dependsOn);
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(updatedAt, "updatedAt");
    Objects.requireNonNull(task, "task");
  }
}
