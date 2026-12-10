package com.metopsis.engine;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Progress of a running job.
 *
 * @param percent 0–100, absent when the total is unknown
 * @param detail short human-readable detail, e.g. {@code 2.4x, 96 fps, ETA 0:03:12}
 */
public record JobProgress(OptionalDouble percent, Optional<String> detail) {

  public JobProgress {
    Objects.requireNonNull(percent);
    Objects.requireNonNull(detail);
    if (percent.isPresent() && (percent.getAsDouble() < 0 || percent.getAsDouble() > 100)) {
      throw new IllegalArgumentException("percent out of range: " + percent.getAsDouble());
    }
  }

  public static JobProgress of(double percent, String detail) {
    return new JobProgress(OptionalDouble.of(percent), Optional.ofNullable(detail));
  }

  public static JobProgress indeterminate(String detail) {
    return new JobProgress(OptionalDouble.empty(), Optional.ofNullable(detail));
  }
}
