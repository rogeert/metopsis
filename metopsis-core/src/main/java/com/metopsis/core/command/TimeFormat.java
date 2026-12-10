package com.metopsis.core.command;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Objects;

/** Renders durations in FFmpeg's time syntax (decimal seconds, microsecond precision). */
final class TimeFormat {

  private TimeFormat() {}

  static String seconds(Duration duration) {
    Objects.requireNonNull(duration, "duration");
    if (duration.isNegative()) {
      throw new IllegalArgumentException("Negative duration: " + duration);
    }
    BigDecimal micros = BigDecimal.valueOf(duration.getSeconds() * 1_000_000L + duration.getNano() / 1_000);
    return micros.movePointLeft(6).stripTrailingZeros().toPlainString();
  }
}
