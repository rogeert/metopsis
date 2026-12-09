package com.metopsis.core.media.ladder;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * An encoding ladder: the rungs a source may be encoded into. Rungs above the source resolution
 * are never used; see {@link LadderPlanner}.
 */
public record Ladder(List<Rung> rungs) {

  public Ladder {
    if (rungs.isEmpty()) {
      throw new IllegalArgumentException("A ladder needs at least one rung");
    }
    rungs = rungs.stream().sorted(Comparator.comparingLong(Rung::boxPixels).reversed()).toList();
  }

  public static Ladder of(Rung... rungs) {
    return new Ladder(Arrays.asList(rungs));
  }

  /** 1080p down to 360p: the default for catalogue VOD. */
  public static Ladder standard() {
    return of(
        new Rung("1080p", 1920, 1080, 5000),
        new Rung("720p", 1280, 720, 2800),
        new Rung("480p", 854, 480, 1400),
        new Rung("360p", 640, 360, 800));
  }

  /** {@link #standard()} plus 1440p and 2160p. Pair with HEVC or AV1 at these sizes. */
  public static Ladder uhd() {
    return of(
        new Rung("2160p", 3840, 2160, 16000),
        new Rung("1440p", 2560, 1440, 9000),
        new Rung("1080p", 1920, 1080, 5000),
        new Rung("720p", 1280, 720, 2800),
        new Rung("480p", 854, 480, 1400),
        new Rung("360p", 640, 360, 800));
  }
}
