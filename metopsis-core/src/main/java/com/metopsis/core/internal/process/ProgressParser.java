package com.metopsis.core.internal.process;

import com.metopsis.core.execution.Progress;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.Consumer;

/**
 * Incremental parser for FFmpeg's {@code -progress} output: blocks of {@code key=value} lines, each
 * terminated by {@code progress=continue} or {@code progress=end}.
 *
 * <p>Not thread-safe; owned by the single thread draining stdout.
 */
public final class ProgressParser {

  private final Consumer<Progress> sink;
  private final Map<String, String> block = new HashMap<>();
  private Duration lastOutTime = Duration.ZERO;

  public ProgressParser(Consumer<Progress> sink) {
    this.sink = sink;
  }

  public void accept(String line) {
    int eq = line.indexOf('=');
    if (eq <= 0) {
      return;
    }
    String key = line.substring(0, eq).trim();
    String value = line.substring(eq + 1).trim();
    if (!key.equals("progress")) {
      block.put(key, value);
      return;
    }
    sink.accept(toProgress(value.equals("end")));
    block.clear();
  }

  private Progress toProgress(boolean finished) {
    // out_time_us is authoritative; out_time_ms is historically also in microseconds.
    long outTimeMicros = parseLong(block.get("out_time_us"), parseLong(block.get("out_time_ms"), -1));
    if (outTimeMicros >= 0) {
      lastOutTime = Duration.ofNanos(outTimeMicros * 1_000);
    }
    return new Progress(
        parseLong(block.get("frame"), 0),
        parseDouble(block.get("fps")).orElse(0.0),
        lastOutTime,
        parseLong(block.get("total_size"), 0),
        parseDouble(stripSuffix(block.get("bitrate"), "kbits/s")),
        parseDouble(stripSuffix(block.get("speed"), "x")),
        parseLong(block.get("dup_frames"), 0),
        parseLong(block.get("drop_frames"), 0),
        finished);
  }

  private static String stripSuffix(String value, String suffix) {
    if (value == null) {
      return null;
    }
    String v = value.trim();
    return v.endsWith(suffix) ? v.substring(0, v.length() - suffix.length()).trim() : v;
  }

  private static long parseLong(String value, long fallback) {
    if (value == null || value.isEmpty() || value.equals("N/A")) {
      return fallback;
    }
    try {
      return Long.parseLong(value.trim());
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  private static OptionalDouble parseDouble(String value) {
    if (value == null || value.isEmpty() || value.equals("N/A")) {
      return OptionalDouble.empty();
    }
    try {
      double d = Double.parseDouble(value.trim());
      return Double.isFinite(d) ? OptionalDouble.of(d) : OptionalDouble.empty();
    } catch (NumberFormatException e) {
      return OptionalDouble.empty();
    }
  }
}
