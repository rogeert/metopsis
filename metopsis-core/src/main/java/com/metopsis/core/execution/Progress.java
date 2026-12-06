package com.metopsis.core.execution;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * One progress report, parsed from FFmpeg's machine-readable {@code -progress} stream.
 *
 * @param frame frames written so far (0 for audio-only outputs)
 * @param fps current encoding speed in frames per second
 * @param outTime media time written so far
 * @param totalSizeBytes bytes written so far
 * @param bitrateKbps current output bitrate, absent while unknown
 * @param speed real-time factor (2.0 = twice as fast as playback), absent while unknown
 * @param duplicatedFrames frames duplicated to keep the output rate
 * @param droppedFrames frames dropped to keep the output rate
 * @param finished whether this is the final report ({@code progress=end})
 */
public record Progress(
    long frame,
    double fps,
    Duration outTime,
    long totalSizeBytes,
    OptionalDouble bitrateKbps,
    OptionalDouble speed,
    long duplicatedFrames,
    long droppedFrames,
    boolean finished) {

  public Progress {
    Objects.requireNonNull(outTime, "outTime");
    Objects.requireNonNull(bitrateKbps, "bitrateKbps");
    Objects.requireNonNull(speed, "speed");
  }

  /** Percentage (0–100) of {@code total} media duration written, if {@code total} is known. */
  public OptionalDouble percentOf(Duration total) {
    if (total == null || total.isZero() || total.isNegative()) {
      return OptionalDouble.empty();
    }
    if (finished) {
      return OptionalDouble.of(100.0);
    }
    double pct = 100.0 * outTime.toNanos() / total.toNanos();
    return OptionalDouble.of(Math.max(0.0, Math.min(100.0, pct)));
  }

  /** Estimated wall-clock time remaining, based on the current speed. */
  public Optional<Duration> estimatedRemaining(Duration total) {
    if (finished) {
      return Optional.of(Duration.ZERO);
    }
    if (total == null || speed.isEmpty() || speed.getAsDouble() <= 0.0) {
      return Optional.empty();
    }
    Duration remainingMedia = total.minus(outTime);
    if (remainingMedia.isNegative()) {
      return Optional.of(Duration.ZERO);
    }
    return Optional.of(Duration.ofNanos((long) (remainingMedia.toNanos() / speed.getAsDouble())));
  }
}
