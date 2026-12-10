package com.metopsis.core.probe;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Container-level information.
 *
 * @param formatName demuxer names, e.g. {@code matroska,webm} or {@code mov,mp4,m4a,3gp,3g2,mj2}
 */
public record Format(
    String filename,
    String formatName,
    Optional<String> formatLongName,
    int streamCount,
    Optional<Duration> startTime,
    Optional<Duration> duration,
    OptionalLong sizeBytes,
    OptionalLong bitRate,
    Map<String, String> tags) {

  public Format {
    Objects.requireNonNull(filename);
    Objects.requireNonNull(formatName);
    Objects.requireNonNull(formatLongName);
    Objects.requireNonNull(startTime);
    Objects.requireNonNull(duration);
    Objects.requireNonNull(sizeBytes);
    Objects.requireNonNull(bitRate);
    tags = Map.copyOf(tags);
  }
}
