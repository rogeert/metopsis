package com.metopsis.jobs.postgres;

import java.time.Duration;
import java.util.Objects;

/**
 * Tuning of {@link PostgresJobStore}.
 *
 * @param workerId names this worker's change-feed connection ({@code application_name =
 *     metopsis-feed-<workerId>}) so operators can find it in {@code pg_stat_activity}
 * @param resyncMargin after the feed reconnects, rows changed since the last one seen, minus this
 *     margin, are re-read. It must exceed the longest write transaction: every store write is one
 *     short statement, so seconds are plenty. The exception is {@code insertAll} of more than 1000
 *     jobs, which is one transaction of several statements: its rows carry the time of their own
 *     statement, so such a batch must commit within this margin of its first statement (it takes
 *     milliseconds; raise the margin if you insert batches of many thousands over a slow link).
 *     Commits out of clock order inside the margin are still caught.
 * @param feedCheck how long the feed waits for a notification before checking its connection is
 *     alive. It never polls the table; it only bounds how fast a dead connection is noticed.
 * @param maxReconnectBackoff the feed reconnects after 250 ms, doubling up to this
 */
public record PostgresStoreOptions(
    String workerId, Duration resyncMargin, Duration feedCheck, Duration maxReconnectBackoff) {

  public PostgresStoreOptions {
    Objects.requireNonNull(workerId, "workerId");
    Objects.requireNonNull(resyncMargin, "resyncMargin");
    Objects.requireNonNull(feedCheck, "feedCheck");
    Objects.requireNonNull(maxReconnectBackoff, "maxReconnectBackoff");
    if (workerId.isBlank()) {
      throw new IllegalArgumentException("workerId must not be blank");
    }
    if (resyncMargin.isNegative()) {
      throw new IllegalArgumentException("resyncMargin must not be negative");
    }
    if (feedCheck.toMillis() < 1 || feedCheck.toMillis() > Integer.MAX_VALUE) {
      throw new IllegalArgumentException("feedCheck must be between 1 ms and 24 days");
    }
    if (maxReconnectBackoff.compareTo(Duration.ofMillis(250)) < 0) {
      throw new IllegalArgumentException("maxReconnectBackoff must be at least 250 ms");
    }
  }

  public static PostgresStoreOptions defaults(String workerId) {
    return new PostgresStoreOptions(workerId, Duration.ofSeconds(5), Duration.ofSeconds(10), Duration.ofSeconds(30));
  }

  public PostgresStoreOptions withResyncMargin(Duration value) {
    return new PostgresStoreOptions(workerId, value, feedCheck, maxReconnectBackoff);
  }

  public PostgresStoreOptions withFeedCheck(Duration value) {
    return new PostgresStoreOptions(workerId, resyncMargin, value, maxReconnectBackoff);
  }

  public PostgresStoreOptions withMaxReconnectBackoff(Duration value) {
    return new PostgresStoreOptions(workerId, resyncMargin, feedCheck, value);
  }
}
