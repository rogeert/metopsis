package com.metopsis.cli;

import java.time.Duration;
import java.util.Locale;

final class Durations {

  private Durations() {}

  /** {@code 1:02:03} or {@code 2:03}. */
  static String clock(Duration d) {
    long h = d.toHours();
    return h > 0
        ? String.format(Locale.ROOT, "%d:%02d:%02d", h, d.toMinutesPart(), d.toSecondsPart())
        : String.format(Locale.ROOT, "%d:%02d", d.toMinutesPart(), d.toSecondsPart());
  }
}
