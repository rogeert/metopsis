package com.metopsis.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class VersionAndCapabilitiesTest {

  @Test
  void parsesReleaseDistroAndDevelopmentBuilds() {
    Version release = Version.parseBanner("ffmpeg version 8.0 Copyright (c) 2000-2025");
    assertEquals(0, release.compareTo(Version.of(8, 0)));
    assertFalse(release.development());
    Version distro = Version.parseBanner("ffmpeg version 6.1.1-3ubuntu5 Copyright (c) 2000-2023 the FFmpeg developers");
    assertEquals(6, distro.major());
    assertEquals(1, distro.patch());
    assertEquals(8, Version.parse("n8.0.1").major());
    assertEquals(0, Version.parse("8.0-full_build-www.gyan.dev").minor());

    Version master = Version.parse("N-121000-g0123456789-20251001");
    assertTrue(master.development());
    assertTrue(master.isAtLeast(FFmpegBinary.MINIMUM_SUPPORTED));
    assertThrows(MetopsisException.class, () -> Version.parseBanner("garbage"));
  }

  @Test
  void comparesVersions() {
    assertTrue(Version.parse("8.0.1").isAtLeast(Version.of(8, 0)));
    assertFalse(Version.parse("7.1.2").isAtLeast(Version.of(8, 0)));
  }

  @Test
  void parsesCapabilityListings() {
    String encoders =
        """
        Encoders:
         V..... = Video
         A..... = Audio
         ------
         V....D libx264              libx264 H.264 / AVC / MPEG-4 AVC (codec h264)
         V....D h264_nvenc           NVIDIA NVENC H.264 encoder (codec h264)
         A....D aac                  AAC (Advanced Audio Coding)
        """;
    assertEquals(Set.of("libx264", "h264_nvenc", "aac"), Capabilities.parseCodecs(encoders));

    String filters =
        """
        Filters:
          T.. = Timeline support
          A = Audio input/output
         ... abench            A->A       Benchmark part of a filtergraph.
         ..C scale             V->V       Scale the input video size and/or convert the image format.
         ... testsrc2          |->V       Generate another test pattern.
        """;
    assertEquals(Set.of("abench", "scale", "testsrc2"), Capabilities.parseFilters(filters));

    // FFmpeg 8 has two flag columns (no "C" command-support column).
    String filtersV8 =
        """
        Filters:
          T.. = Timeline support
          .S. = Slice threading
          | = Source or sink filter
         TS aap               AA->A      Apply Affine Projection algorithm to first audio stream.
         .. scale             V->V       Scale the input video size and/or convert the image format.
         .. split             V->N       Pass on the input to N video outputs.
         .. testsrc2          |->V       Generate another test pattern.
        """;
    assertEquals(Set.of("aap", "scale", "split", "testsrc2"), Capabilities.parseFilters(filtersV8));

    assertEquals(
        Set.of("cuda", "vaapi"),
        Capabilities.parseHardwareAccelerations("Hardware acceleration methods:\ncuda\nvaapi\n\n"));
  }
}
