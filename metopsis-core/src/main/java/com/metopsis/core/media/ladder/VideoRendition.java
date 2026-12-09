package com.metopsis.core.media.ladder;

import com.metopsis.core.media.CodecLevel;
import java.util.Objects;

/**
 * A planned video rendition.
 *
 * @param name the ladder rung's name, directory-safe, e.g. {@code 1080p} (folder {@code video/1080p})
 * @param bitrateKbps target average bitrate
 * @param maxRateKbps VBV peak rate
 * @param bufferSizeKbps VBV buffer size
 * @param frameRate output frame rate (the source's)
 * @param level codec level that accommodates size, frame rate and peak rate
 */
public record VideoRendition(
    String name,
    int width,
    int height,
    int bitrateKbps,
    int maxRateKbps,
    int bufferSizeKbps,
    double frameRate,
    CodecLevel level) {

  public VideoRendition {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(level, "level");
    if (width % 2 != 0 || height % 2 != 0) {
      throw new IllegalArgumentException("4:2:0 needs even dimensions: " + width + "x" + height);
    }
  }
}
