package com.metopsis.engine;

import java.util.Objects;
import java.util.UUID;

/** Job identity. */
public record JobId(UUID value) implements Comparable<JobId> {

  public JobId {
    Objects.requireNonNull(value, "value");
  }

  public static JobId random() {
    return new JobId(UUID.randomUUID());
  }

  public static JobId parse(String text) {
    return new JobId(UUID.fromString(text));
  }

  @Override
  public int compareTo(JobId other) {
    // unsigned, like PostgreSQL's uuid ordering (UUID.compareTo is signed)
    int byMost = Long.compareUnsigned(value.getMostSignificantBits(), other.value.getMostSignificantBits());
    return byMost != 0
        ? byMost
        : Long.compareUnsigned(value.getLeastSignificantBits(), other.value.getLeastSignificantBits());
  }

  @Override
  public String toString() {
    return value.toString();
  }
}
