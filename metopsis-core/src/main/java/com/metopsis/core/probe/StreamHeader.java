package com.metopsis.core.probe;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/**
 * Properties shared by every stream type.
 *
 * @param index absolute stream index in the container
 * @param codecName short codec name, e.g. {@code h264}; empty for unknown codecs
 * @param codecLongName descriptive codec name
 * @param profile codec profile, e.g. {@code High} or {@code LC}
 * @param timeBase stream time base
 * @param duration stream duration; for Matroska taken from the {@code DURATION} tag
 * @param bitRate bit rate in bits per second
 * @param tags container metadata tags as reported
 * @param dispositions the disposition flags that are set, e.g. {@code default}, {@code forced}
 */
public record StreamHeader(
    int index,
    Optional<String> codecName,
    Optional<String> codecLongName,
    Optional<String> profile,
    Optional<Rational> timeBase,
    Optional<Duration> duration,
    OptionalLong bitRate,
    Map<String, String> tags,
    Set<String> dispositions) {

  public StreamHeader {
    Objects.requireNonNull(codecName);
    Objects.requireNonNull(codecLongName);
    Objects.requireNonNull(profile);
    Objects.requireNonNull(timeBase);
    Objects.requireNonNull(duration);
    Objects.requireNonNull(bitRate);
    tags = Map.copyOf(tags);
    dispositions = Set.copyOf(dispositions);
  }

  /** ISO 639-2 language tag, if present and not {@code und}. */
  public Optional<String> language() {
    return tag("language").filter(l -> !l.equalsIgnoreCase("und"));
  }

  public Optional<String> title() {
    return tag("title");
  }

  /** Case-insensitive tag lookup (Matroska upper-cases tags, MP4 does not). */
  public Optional<String> tag(String name) {
    return tags.entrySet().stream()
        .filter(e -> e.getKey().equalsIgnoreCase(name))
        .map(Map.Entry::getValue)
        .findFirst();
  }

  public boolean isDefault() {
    return dispositions.contains("default");
  }

  public boolean isForced() {
    return dispositions.contains("forced");
  }
}
