package com.metopsis.core.hls;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * A variant stream ({@code EXT-X-STREAM-INF}).
 *
 * @param bandwidth peak bit rate in bits per second, audio included
 * @param averageBandwidth average bit rate in bits per second, audio included
 * @param codecs RFC 6381 codec strings, e.g. {@code avc1.640028}, {@code mp4a.40.2}
 * @param audioGroup {@code GROUP-ID} of the audio renditions to combine with this variant
 * @param subtitlesGroup {@code GROUP-ID} of the subtitle renditions
 */
public record VariantStream(
    String uri,
    long bandwidth,
    OptionalLong averageBandwidth,
    List<String> codecs,
    Optional<Resolution> resolution,
    OptionalDouble frameRate,
    Optional<String> audioGroup,
    Optional<String> subtitlesGroup) {

  public VariantStream {
    Objects.requireNonNull(uri, "uri");
    if (bandwidth <= 0) {
      throw new IllegalArgumentException("BANDWIDTH must be positive");
    }
    Objects.requireNonNull(averageBandwidth, "averageBandwidth");
    codecs = List.copyOf(codecs);
    Objects.requireNonNull(resolution, "resolution");
    Objects.requireNonNull(frameRate, "frameRate");
    Objects.requireNonNull(audioGroup, "audioGroup");
    Objects.requireNonNull(subtitlesGroup, "subtitlesGroup");
  }

  /** Width × height in pixels. */
  public record Resolution(int width, int height) {
    public Resolution {
      if (width <= 0 || height <= 0) {
        throw new IllegalArgumentException("Invalid resolution " + width + "x" + height);
      }
    }

    @Override
    public String toString() {
      return width + "x" + height;
    }
  }
}
