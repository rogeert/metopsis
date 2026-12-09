package com.metopsis.client;

import com.metopsis.api.JobState;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Which jobs {@link MetopsisClient#jobs} returns, newest first.
 *
 * @param statuses empty for any status
 * @param group null for any group
 * @param labels every one must match
 * @param limit 1 to 1000
 * @param before null for the newest page; else the id of the oldest job already seen, to get the next older page
 */
public record JobFilter(Set<JobState> statuses, String group, Map<String, String> labels, int limit, String before) {

  public static final int DEFAULT_LIMIT = 100;

  public JobFilter {
    statuses = statuses.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(statuses));
    labels = Map.copyOf(labels);
    if (limit < 1 || limit > 1000) {
      throw new IllegalArgumentException("limit must be between 1 and 1000, got " + limit);
    }
  }

  public static JobFilter all() {
    return new JobFilter(Set.of(), null, Map.of(), DEFAULT_LIMIT, null);
  }

  public JobFilter withStatuses(Set<JobState> statuses) {
    return new JobFilter(statuses, group, labels, limit, before);
  }

  public JobFilter withGroup(String group) {
    return new JobFilter(statuses, group, labels, limit, before);
  }

  public JobFilter withLabel(String key, String value) {
    Map<String, String> more = new LinkedHashMap<>(labels);
    more.put(key, value);
    return new JobFilter(statuses, group, more, limit, before);
  }

  public JobFilter withLimit(int limit) {
    return new JobFilter(statuses, group, labels, limit, before);
  }

  public JobFilter withBefore(String id) {
    return new JobFilter(statuses, group, labels, limit, id);
  }
}
