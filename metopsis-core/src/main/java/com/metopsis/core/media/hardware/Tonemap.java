package com.metopsis.core.media.hardware;

import com.metopsis.core.filter.Filter;
import com.metopsis.core.media.MediaPlanningException;
import java.util.List;

/** HDR (PQ/HLG) to SDR BT.709 tone mapping. */
final class Tonemap {

  private Tonemap() {}

  /**
   * The zimg chain: linearize, convert primaries to BT.709 in float, tone-map with Hable, then back
   * to BT.709 limited range.
   */
  static List<Filter> zimgToSdr() {
    return List.of(
        Filter.of("zscale").arg("t", "linear").arg("npl", "100"),
        Filter.of("format").arg("gbrpf32le"),
        Filter.of("zscale").arg("p", "bt709"),
        Filter.of("tonemap").arg("tonemap", "hable").arg("desat", "0"),
        Filter.of("zscale").arg("t", "bt709").arg("m", "bt709").arg("r", "tv"),
        Filter.of("format").arg("yuv420p"));
  }

  static MediaPlanningException unsupported(String profile) {
    return new MediaPlanningException(
        "HDR source: tone mapping to SDR is only implemented for the cpu profile, not "
            + profile
            + ". Use HardwareProfile.cpu() for this title.");
  }
}
