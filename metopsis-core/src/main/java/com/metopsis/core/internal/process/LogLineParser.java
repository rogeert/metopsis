package com.metopsis.core.internal.process;

import com.metopsis.core.command.LogLevel;
import com.metopsis.core.execution.LogLine;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses stderr lines produced with {@code -loglevel level+<level>}:
 *
 * <pre>
 * [info] Stream mapping:
 * [libx264 @ 0x55f12d29ad80] [info] using SAR=1/1
 * </pre>
 *
 * Lines without a recognizable level prefix are reported as {@link LogLevel#INFO}.
 */
public final class LogLineParser {

  private static final Pattern PREFIXED =
      Pattern.compile(
          "^(?:\\[([^\\]]+)\\] )?\\[(quiet|panic|fatal|error|warning|info|verbose|debug|trace)\\] ?(.*)$");

  private LogLineParser() {}

  public static LogLine parse(String raw) {
    Matcher m = PREFIXED.matcher(raw);
    if (!m.matches()) {
      return new LogLine(LogLevel.INFO, Optional.empty(), raw);
    }
    LogLevel level = LogLevel.fromFfmpegName(m.group(2)).orElse(LogLevel.INFO);
    return new LogLine(level, Optional.ofNullable(m.group(1)), m.group(3));
  }
}
