package com.metopsis.core.media;

import com.metopsis.core.Capabilities;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Encoders, filters and hardware accelerations a plan needs. Checked against {@link Capabilities}
 * before encoding so a missing {@code h264_nvenc} fails in milliseconds, not minutes into a job.
 */
public record Requirements(Set<String> encoders, Set<String> filters, Set<String> hardwareAccelerations) {

  public Requirements {
    encoders = Set.copyOf(encoders);
    filters = Set.copyOf(filters);
    hardwareAccelerations = Set.copyOf(hardwareAccelerations);
  }

  public static Requirements none() {
    return new Requirements(Set.of(), Set.of(), Set.of());
  }

  public Requirements plus(Requirements other) {
    return new Requirements(
        union(encoders, other.encoders),
        union(filters, other.filters),
        union(hardwareAccelerations, other.hardwareAccelerations));
  }

  public Requirements withEncoder(String name) {
    return plus(new Requirements(Set.of(name), Set.of(), Set.of()));
  }

  public Requirements withFilters(String... names) {
    return plus(new Requirements(Set.of(), Set.of(names), Set.of()));
  }

  public Requirements withHardwareAcceleration(String name) {
    return plus(new Requirements(Set.of(), Set.of(), Set.of(name)));
  }

  /** Human-readable list of what {@code capabilities} lacks; empty if everything is there. */
  public List<String> missingFrom(Capabilities capabilities) {
    List<String> missing = new ArrayList<>();
    new TreeSet<>(encoders).stream().filter(e -> !capabilities.hasEncoder(e)).forEach(e -> missing.add("encoder " + e));
    new TreeSet<>(filters).stream().filter(f -> !capabilities.hasFilter(f)).forEach(f -> missing.add("filter " + f));
    new TreeSet<>(hardwareAccelerations).stream()
        .filter(h -> !capabilities.hasHardwareAcceleration(h))
        .forEach(h -> missing.add("hwaccel " + h));
    return missing;
  }

  /** @throws MediaPlanningException listing everything that is missing */
  public void requireSatisfiedBy(Capabilities capabilities) {
    List<String> missing = missingFrom(capabilities);
    if (!missing.isEmpty()) {
      throw new MediaPlanningException("This FFmpeg build lacks: " + String.join(", ", missing));
    }
  }

  private static Set<String> union(Set<String> a, Set<String> b) {
    Set<String> s = new TreeSet<>(a);
    s.addAll(b);
    return s;
  }
}
