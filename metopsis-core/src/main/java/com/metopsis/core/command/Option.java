package com.metopsis.core.command;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A single FFmpeg command-line option: either a flag ({@code -an}) or a key/value pair ({@code -c:v
 * libx264}).
 *
 * <p>Options are position-sensitive in FFmpeg: an option applies to the next input or output file.
 * That is why options are never free-floating in this model; they always belong to {@link
 * GlobalOptions}, an {@link Input} or an {@link Output}.
 *
 * @param name option name including the leading dash, e.g. {@code -c:v}
 * @param value option value, or {@code null} for a flag
 */
public record Option(String name, String value) {

  public Option {
    Objects.requireNonNull(name, "name");
    if (name.length() < 2 || name.charAt(0) != '-' || name.chars().anyMatch(Character::isWhitespace)) {
      throw new IllegalArgumentException("Invalid option name: '" + name + "'");
    }
  }

  /** A valueless option such as {@code -an} or {@code -re}. */
  public static Option flag(String name) {
    return new Option(name, null);
  }

  /** A key/value option. The value may be empty (e.g. {@code -metadata title=}) but not null. */
  public static Option of(String name, String value) {
    return new Option(name, Objects.requireNonNull(value, "value"));
  }

  /**
   * A per-stream option, e.g. {@code of("-c", StreamSpecifier.video(0), "libx264")} renders as
   * {@code -c:v:0 libx264}.
   */
  public static Option of(String name, StreamSpecifier stream, String value) {
    return of(name + ":" + stream.toOptionSuffix(), value);
  }

  public boolean isFlag() {
    return value == null;
  }

  public Optional<String> valueIfPresent() {
    return Optional.ofNullable(value);
  }

  /** The tokens this option contributes to the process argument list. */
  public List<String> tokens() {
    return isFlag() ? List.of(name) : List.of(name, value);
  }
}
