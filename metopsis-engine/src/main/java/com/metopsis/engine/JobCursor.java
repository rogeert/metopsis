package com.metopsis.engine;

import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;

/**
 * A position in the newest-first job listing ({@code createdAt} descending, then {@code id}
 * descending). Jobs of one batch share a creation instant, so the id breaks the tie: a page that
 * ends inside a batch continues without repeating or skipping a job.
 */
public record JobCursor(Instant createdAt, JobId id) {

  /** The listing order: newest first, ties by id descending. */
  public static final Comparator<Job> NEWEST_FIRST =
      Comparator.comparing(Job::createdAt).thenComparing(Job::id).reversed();

  public JobCursor {
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(id, "id");
  }

  public static JobCursor of(Job job) {
    return new JobCursor(job.createdAt(), job.id());
  }

  /** Whether {@code job} comes after this position in the listing. */
  public boolean precedes(Job job) {
    int byTime = job.createdAt().compareTo(createdAt);
    return byTime < 0 || (byTime == 0 && job.id().compareTo(id) < 0);
  }
}
