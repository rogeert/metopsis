package com.metopsis.core.command;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An FFmpeg stream specifier such as {@code 0:v:0}, {@code a:1} or {@code 1:s?}.
 *
 * <p>The same value serves two purposes that FFmpeg renders differently:
 *
 * <ul>
 *   <li>{@code -map} arguments, which reference an <em>input</em> file: {@link #toMapArgument()}
 *       → {@code 0:v:0}
 *   <li>per-stream option suffixes, which reference <em>output</em> streams and never carry a file
 *       index: {@link #toOptionSuffix()} → {@code v:0}
 * </ul>
 *
 * @param input input file index (required for {@code -map}, forbidden for option suffixes)
 * @param type stream type, if restricted
 * @param index stream index within the type (or within the file if no type)
 * @param optional whether a missing stream is tolerated ({@code ?} suffix, {@code -map} only)
 */
public record StreamSpecifier(
    OptionalInt input, Optional<StreamType> type, OptionalInt index, boolean optional) {

  private static final Pattern MAP_FORM =
      Pattern.compile("^(\\d+)(?::([vVasdt]))?(?::(\\d+))?(\\?)?$");

  public StreamSpecifier {
    Objects.requireNonNull(input, "input");
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(index, "index");
    requireNonNegative(input, "input");
    requireNonNegative(index, "index");
  }

  /** Every stream. */
  public static StreamSpecifier all() {
    return new StreamSpecifier(OptionalInt.empty(), Optional.empty(), OptionalInt.empty(), false);
  }

  public static StreamSpecifier of(StreamType type) {
    return new StreamSpecifier(OptionalInt.empty(), Optional.of(type), OptionalInt.empty(), false);
  }

  public static StreamSpecifier of(StreamType type, int index) {
    return new StreamSpecifier(OptionalInt.empty(), Optional.of(type), OptionalInt.of(index), false);
  }

  public static StreamSpecifier video() {
    return of(StreamType.VIDEO);
  }

  public static StreamSpecifier video(int index) {
    return of(StreamType.VIDEO, index);
  }

  public static StreamSpecifier audio() {
    return of(StreamType.AUDIO);
  }

  public static StreamSpecifier audio(int index) {
    return of(StreamType.AUDIO, index);
  }

  public static StreamSpecifier subtitle() {
    return of(StreamType.SUBTITLE);
  }

  public static StreamSpecifier subtitle(int index) {
    return of(StreamType.SUBTITLE, index);
  }

  /** One stream by its absolute index in the input, e.g. {@code 0:3} (as reported by FFprobe). */
  public static StreamSpecifier stream(int inputIndex, int streamIndex) {
    return new StreamSpecifier(
        OptionalInt.of(inputIndex), Optional.empty(), OptionalInt.of(streamIndex), false);
  }

  /** All streams of input file {@code inputIndex}. */
  public static StreamSpecifier input(int inputIndex) {
    return all().fromInput(inputIndex);
  }

  /** Parses the {@code -map} form: {@code file[:type][:index][?]}. */
  public static StreamSpecifier parse(String text) {
    Matcher m = MAP_FORM.matcher(Objects.requireNonNull(text, "text"));
    if (!m.matches()) {
      throw new IllegalArgumentException("Unsupported stream specifier: '" + text + "'");
    }
    return new StreamSpecifier(
        OptionalInt.of(Integer.parseInt(m.group(1))),
        Optional.ofNullable(m.group(2)).map(StreamType::fromCode),
        m.group(3) == null ? OptionalInt.empty() : OptionalInt.of(Integer.parseInt(m.group(3))),
        m.group(4) != null);
  }

  public StreamSpecifier fromInput(int inputIndex) {
    return new StreamSpecifier(OptionalInt.of(inputIndex), type, index, optional);
  }

  /** Marks the specifier optional: {@code -map} will not fail when no stream matches. */
  public StreamSpecifier asOptional() {
    return new StreamSpecifier(input, type, index, true);
  }

  /** Renders the {@code -map} argument, e.g. {@code 0:a:1?}. */
  public String toMapArgument() {
    if (input.isEmpty()) {
      throw new IllegalStateException("A -map stream specifier needs an input index: " + this);
    }
    StringBuilder sb = new StringBuilder().append(input.getAsInt());
    type.ifPresent(t -> sb.append(':').append(t.code()));
    index.ifPresent(i -> sb.append(':').append(i));
    if (optional) {
      sb.append('?');
    }
    return sb.toString();
  }

  /** Renders the suffix of a per-stream option, e.g. {@code v:0} in {@code -c:v:0}. */
  public String toOptionSuffix() {
    if (input.isPresent()) {
      throw new IllegalStateException(
          "Per-stream options address output streams and cannot carry an input index: " + this);
    }
    if (optional) {
      throw new IllegalStateException("'?' is only valid in -map: " + this);
    }
    if (type.isEmpty() && index.isEmpty()) {
      throw new IllegalStateException("An option suffix needs a type or an index");
    }
    StringBuilder sb = new StringBuilder();
    type.ifPresent(t -> sb.append(t.code()));
    index.ifPresent(i -> sb.append(sb.isEmpty() ? "" : ":").append(i));
    return sb.toString();
  }

  private static void requireNonNegative(OptionalInt value, String name) {
    if (value.isPresent() && value.getAsInt() < 0) {
      throw new IllegalArgumentException(name + " must be >= 0");
    }
  }
}
