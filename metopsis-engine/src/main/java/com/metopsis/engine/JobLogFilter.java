package com.metopsis.engine;

import com.metopsis.core.command.LogLevel;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Decides which job log lines are persisted, like a logback level configuration: the longest
 * dotted logger prefix wins (matching on whole name segments), otherwise the root level applies.
 * A line passes when its level is at least as severe as the configured threshold; {@code off}
 * drops everything.
 */
public record JobLogFilter(LogLevel root, Map<String, LogLevel> loggers) {

  public JobLogFilter {
    Objects.requireNonNull(root, "root");
    loggers = Map.copyOf(loggers);
  }

  /** Level names: trace, debug, verbose, info, warn (or warning), error, fatal, off. */
  public static JobLogFilter parse(String root, Map<String, String> loggers) {
    Map<String, LogLevel> parsed = new HashMap<>();
    loggers.forEach((name, level) -> parsed.put(name, level(level)));
    return new JobLogFilter(level(root), parsed);
  }

  public boolean accepts(String logger, LogLevel level) {
    LogLevel threshold = root;
    String best = null;
    for (Map.Entry<String, LogLevel> entry : loggers.entrySet()) {
      String prefix = entry.getKey();
      boolean matches = logger.equals(prefix) || logger.startsWith(prefix + ".");
      if (matches && (best == null || prefix.length() > best.length())) {
        best = prefix;
        threshold = entry.getValue();
      }
    }
    return threshold != LogLevel.QUIET && level != LogLevel.QUIET && level.isAtLeastAsSevereAs(threshold);
  }

  private static LogLevel level(String name) {
    return switch (name.strip().toLowerCase(Locale.ROOT)) {
      case "trace" -> LogLevel.TRACE;
      case "debug" -> LogLevel.DEBUG;
      case "verbose" -> LogLevel.VERBOSE;
      case "info" -> LogLevel.INFO;
      case "warn", "warning" -> LogLevel.WARNING;
      case "error" -> LogLevel.ERROR;
      case "fatal" -> LogLevel.FATAL;
      case "off" -> LogLevel.QUIET;
      default -> throw new IllegalArgumentException("Unknown log level '" + name + "'");
    };
  }
}
