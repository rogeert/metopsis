package com.metopsis.core.media.ladder;

import java.util.Objects;

/**
 * One step of a ladder, defined as a bounding box and an H.264 reference bitrate. The source is
 * fitted into the box preserving its display aspect ratio, so a 2.39:1 film in the 1080p rung comes
 * out 1920×802, not stretched or padded.
 *
 * @param name label, e.g. {@code 1080p}; also the rendition's folder ({@code video/1080p}), so not
 *     blank
 * @param maxWidth box width
 * @param maxHeight box height
 * @param h264BitrateKbps target bitrate for H.264 at the full box size; other codecs and smaller
 *     fitted sizes are derived from it
 */
public record Rung(String name, int maxWidth, int maxHeight, int h264BitrateKbps) {

  public Rung {
    Objects.requireNonNull(name, "name");
    if (name.isBlank()) {
      throw new IllegalArgumentException("A rung needs a name");
    }
    if (maxWidth < 2 || maxHeight < 2 || h264BitrateKbps <= 0) {
      throw new IllegalArgumentException("Invalid rung " + name);
    }
  }

  long boxPixels() {
    return (long) maxWidth * maxHeight;
  }
}
