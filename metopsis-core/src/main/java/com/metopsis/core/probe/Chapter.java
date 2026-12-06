package com.metopsis.core.probe;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/** A chapter marker. */
public record Chapter(long id, Duration start, Duration end, Optional<String> title) {

  public Chapter {
    Objects.requireNonNull(start);
    Objects.requireNonNull(end);
    Objects.requireNonNull(title);
  }
}
