package com.metopsis.core.probe;

import java.util.Optional;

/**
 * An exact ratio such as a frame rate ({@code 30000/1001}) or an aspect ratio ({@code 16:9}).
 * FFprobe reports unknown values as {@code 0/0}; such values parse to an empty {@link Optional}.
 */
public record Rational(long numerator, long denominator) {

  public Rational {
    if (denominator == 0) {
      throw new IllegalArgumentException("denominator must not be 0");
    }
  }

  /** Parses {@code a/b} or {@code a:b}; returns empty for {@code 0/0}, {@code N/A} or garbage. */
  public static Optional<Rational> parse(String text) {
    if (text == null) {
      return Optional.empty();
    }
    int sep = Math.max(text.indexOf('/'), text.indexOf(':'));
    if (sep <= 0) {
      return Optional.empty();
    }
    try {
      long num = Long.parseLong(text.substring(0, sep).trim());
      long den = Long.parseLong(text.substring(sep + 1).trim());
      return den == 0 ? Optional.empty() : Optional.of(new Rational(num, den));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  public double toDouble() {
    return (double) numerator / denominator;
  }

  @Override
  public String toString() {
    return numerator + "/" + denominator;
  }
}
