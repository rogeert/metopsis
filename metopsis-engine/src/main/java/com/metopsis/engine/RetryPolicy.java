package com.metopsis.engine;

import java.time.Duration;
import java.util.Objects;

/**
 * How failed attempts are retried: exponential backoff from {@code initialBackoff}, capped at
 * {@code maxBackoff}.
 *
 * @param maxAttempts total attempts including the first; 1 disables retries
 */
public record RetryPolicy(int maxAttempts, Duration initialBackoff, double multiplier, Duration maxBackoff) {

  public RetryPolicy {
    if (maxAttempts < 1) {
      throw new IllegalArgumentException("maxAttempts must be >= 1");
    }
    Objects.requireNonNull(initialBackoff);
    Objects.requireNonNull(maxBackoff);
    if (multiplier < 1.0) {
      throw new IllegalArgumentException("multiplier must be >= 1");
    }
  }

  public static RetryPolicy none() {
    return new RetryPolicy(1, Duration.ZERO, 1.0, Duration.ZERO);
  }

  /** {@code attempts} total, backoff 30 s doubling up to 10 min. */
  public static RetryPolicy attempts(int attempts) {
    return new RetryPolicy(attempts, Duration.ofSeconds(30), 2.0, Duration.ofMinutes(10));
  }

  public RetryPolicy withBackoff(Duration initial, Duration max) {
    return new RetryPolicy(maxAttempts, initial, multiplier, max);
  }

  /** Delay before attempt {@code nextAttempt} (2 for the first retry). */
  public Duration backoffBefore(int nextAttempt) {
    double factor = Math.pow(multiplier, Math.max(0, nextAttempt - 2));
    long nanos = (long) Math.min(initialBackoff.toNanos() * factor, (double) maxBackoff.toNanos());
    return Duration.ofNanos(Math.max(0, nanos));
  }
}
