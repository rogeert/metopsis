package com.metopsis.core.hls;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * A VOD media playlist. Used for side-loaded tracks such as a single WebVTT file; FFmpeg writes the
 * audio/video media playlists itself.
 */
public record MediaPlaylist(int version, List<Segment> segments) {

  public MediaPlaylist {
    if (version < 1) {
      throw new IllegalArgumentException("version must be >= 1");
    }
    segments = List.copyOf(segments);
    if (segments.isEmpty()) {
      throw new IllegalArgumentException("A media playlist needs at least one segment");
    }
  }

  /** A playlist with a single segment covering {@code duration}, e.g. one WebVTT file. */
  public static MediaPlaylist singleSegment(String uri, Duration duration) {
    return new MediaPlaylist(3, List.of(new Segment(uri, duration)));
  }

  /** {@code EXT-X-TARGETDURATION}: the longest segment, rounded up to whole seconds. */
  public long targetDurationSeconds() {
    return segments.stream()
        .mapToLong(s -> (s.duration().toNanos() + 999_999_999L) / 1_000_000_000L)
        .max()
        .orElse(1);
  }

  public record Segment(String uri, Duration duration) {
    public Segment {
      Objects.requireNonNull(uri, "uri");
      Objects.requireNonNull(duration, "duration");
      if (duration.isNegative() || duration.isZero()) {
        throw new IllegalArgumentException("Segment duration must be positive");
      }
    }
  }
}
