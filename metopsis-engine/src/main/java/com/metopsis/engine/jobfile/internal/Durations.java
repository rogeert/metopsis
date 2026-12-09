package com.metopsis.engine.jobfile.internal;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Human durations: {@code 500ms}, {@code 6s}, {@code 1.5s}, {@code 10m}, {@code 2h}, {@code 1h30m},
 * {@code 1d}, ISO-8601 ({@code PT6S}) or a bare number of seconds.
 */
public final class Durations {

  private static final Pattern PART = Pattern.compile("(\\d+(?:\\.\\d+)?)(ms|s|m|h|d)");

  private Durations() {}

  public static Optional<Duration> parse(Object value) {
    if (value instanceof Number n) {
      return seconds(new BigDecimal(n.toString()));
    }
    if (!(value instanceof String s) || s.isBlank()) {
      return Optional.empty();
    }
    String text = s.trim().toLowerCase(Locale.ROOT);
    if (text.startsWith("p")) {
      try {
        return Optional.of(Duration.parse(text.toUpperCase(Locale.ROOT)));
      } catch (DateTimeParseException e) {
        return Optional.empty();
      }
    }
    if (text.matches("\\d+(\\.\\d+)?")) {
      return seconds(new BigDecimal(text));
    }
    Matcher m = PART.matcher(text);
    Duration total = Duration.ZERO;
    int consumed = 0;
    while (m.find()) {
      if (m.start() != consumed) {
        return Optional.empty();
      }
      BigDecimal amount = new BigDecimal(m.group(1));
      BigDecimal unitMillis =
          switch (m.group(2)) {
            case "ms" -> BigDecimal.ONE;
            case "s" -> BigDecimal.valueOf(1_000);
            case "m" -> BigDecimal.valueOf(60_000);
            case "h" -> BigDecimal.valueOf(3_600_000);
            default -> BigDecimal.valueOf(86_400_000);
          };
      total = total.plusNanos(amount.multiply(unitMillis).movePointRight(6).longValue());
      consumed = m.end();
    }
    return consumed == text.length() && consumed > 0 ? Optional.of(total) : Optional.empty();
  }

  private static Optional<Duration> seconds(BigDecimal seconds) {
    return seconds.signum() < 0 ? Optional.empty() : Optional.of(Duration.ofNanos(seconds.movePointRight(9).longValue()));
  }
}
