package com.metopsis.core;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What an FFmpeg build supports. Lets presets fail fast ("h264_nvenc is not available in this
 * build") instead of failing minutes into a job.
 */
public record Capabilities(
    Set<String> hardwareAccelerations, Set<String> encoders, Set<String> decoders, Set<String> filters) {

  /** {@code " V....D libx264   description"} in {@code -encoders}/{@code -decoders}. */
  private static final Pattern CODEC_LINE = Pattern.compile("^ [VASD][A-Z.]{5} (\\S+)");

  /**
   * {@code " T.C scale   V->V   description"} in {@code -filters} up to FFmpeg 7; FFmpeg 8 dropped
   * the command-support column ({@code " TS scale   V->V"}), so the third flag is optional.
   */
  private static final Pattern FILTER_LINE = Pattern.compile("^ [T.][S.][C.]? (\\S+)\\s+\\S+->\\S+");

  public Capabilities {
    hardwareAccelerations = Set.copyOf(hardwareAccelerations);
    encoders = Set.copyOf(encoders);
    decoders = Set.copyOf(decoders);
    filters = Set.copyOf(filters);
  }

  public boolean hasEncoder(String name) {
    return encoders.contains(name);
  }

  public boolean hasDecoder(String name) {
    return decoders.contains(name);
  }

  public boolean hasFilter(String name) {
    return filters.contains(name);
  }

  public boolean hasHardwareAcceleration(String method) {
    return hardwareAccelerations.contains(method);
  }

  /** Throws if {@code encoder} is missing. */
  public void requireEncoder(String encoder) {
    if (!hasEncoder(encoder)) {
      throw new MetopsisException("Encoder '" + encoder + "' is not available in this FFmpeg build");
    }
  }

  static Set<String> parseHardwareAccelerations(String output) {
    Set<String> methods = new LinkedHashSet<>();
    output
        .lines()
        .map(String::trim)
        .filter(l -> !l.isEmpty() && !l.endsWith(":"))
        .forEach(methods::add);
    return methods;
  }

  static Set<String> parseCodecs(String output) {
    return collect(output, CODEC_LINE);
  }

  static Set<String> parseFilters(String output) {
    return collect(output, FILTER_LINE);
  }

  private static Set<String> collect(String output, Pattern pattern) {
    Set<String> names = new LinkedHashSet<>();
    output
        .lines()
        .forEach(
            line -> {
              Matcher m = pattern.matcher(line);
              if (m.find() && !m.group(1).equals("=")) {
                names.add(m.group(1));
              }
            });
    return names;
  }
}
