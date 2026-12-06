package com.metopsis.jobs;

import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Filter for listing jobs. Empty criteria match everything. Results are ordered newest first.
 *
 * @param limit maximum number of results
 */
public record JobQuery(Set<JobStatus> statuses, Optional<String> group, Map<String, String> labels, int limit) {

  public JobQuery {
    statuses = statuses.isEmpty() ? Set.of() : EnumSet.copyOf(statuses);
    Objects.requireNonNull(group);
    labels = Map.copyOf(labels);
    if (limit < 1) {
      throw new IllegalArgumentException("limit must be >= 1");
    }
  }

  public static JobQuery all() {
    return new JobQuery(Set.of(), Optional.empty(), Map.of(), 1000);
  }

  /** WAITING, QUEUED and RUNNING jobs. */
  public static JobQuery active() {
    return all().withStatuses(Set.of(JobStatus.WAITING, JobStatus.QUEUED, JobStatus.RUNNING));
  }

  public JobQuery withStatuses(Set<JobStatus> value) {
    return new JobQuery(value, group, labels, limit);
  }

  public JobQuery withGroup(String value) {
    return new JobQuery(statuses, Optional.of(value), labels, limit);
  }

  public JobQuery withLabel(String key, String value) {
    Map<String, String> copy = new java.util.HashMap<>(labels);
    copy.put(key, value);
    return new JobQuery(statuses, group, copy, limit);
  }

  public JobQuery withLimit(int value) {
    return new JobQuery(statuses, group, labels, value);
  }

  public boolean matches(Job job) {
    return (statuses.isEmpty() || statuses.contains(job.status()))
        && (group.isEmpty() || group.equals(job.group()))
        && job.spec().hasLabels(labels);
  }
}
