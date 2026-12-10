package com.metopsis.core;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An FFmpeg release version parsed from {@code ffmpeg -version}.
 *
 * <p>Builds from the development branch ({@code N-121000-g...}, {@code 2025-09-01-git-...}) carry no
 * release number; they are flagged {@link #development()} and considered newer than any release.
 */
public record Version(int major, int minor, int patch, boolean development, String raw)
    implements Comparable<Version> {

  private static final Pattern RELEASE = Pattern.compile("^n?(\\d+)\\.(\\d+)(?:\\.(\\d+))?");
  private static final Pattern BANNER = Pattern.compile("^\\S+ version (\\S+)");

  public Version {
    Objects.requireNonNull(raw, "raw");
  }

  public static Version of(int major, int minor) {
    return new Version(major, minor, 0, false, major + "." + minor);
  }

  /** Parses a version token such as {@code 8.0.1}, {@code n8.0}, {@code 6.1.1-3ubuntu5}. */
  public static Version parse(String token) {
    Matcher m = RELEASE.matcher(Objects.requireNonNull(token, "token").trim());
    if (m.find()) {
      return new Version(
          Integer.parseInt(m.group(1)),
          Integer.parseInt(m.group(2)),
          m.group(3) == null ? 0 : Integer.parseInt(m.group(3)),
          false,
          token);
    }
    return new Version(Integer.MAX_VALUE, 0, 0, true, token);
  }

  /** Parses the first line of {@code ffmpeg -version} / {@code ffprobe -version}. */
  public static Version parseBanner(String banner) {
    String firstLine = banner.lines().findFirst().orElse("");
    Matcher m = BANNER.matcher(firstLine);
    if (!m.find()) {
      throw new MetopsisException("Unrecognized version banner: '" + firstLine + "'");
    }
    return parse(m.group(1));
  }

  public boolean isAtLeast(Version minimum) {
    return compareTo(minimum) >= 0;
  }

  @Override
  public int compareTo(Version other) {
    int c = Integer.compare(major, other.major);
    if (c == 0) {
      c = Integer.compare(minor, other.minor);
    }
    if (c == 0) {
      c = Integer.compare(patch, other.patch);
    }
    return c;
  }

  @Override
  public String toString() {
    return development ? raw + " (development build)" : major + "." + minor + "." + patch;
  }
}
