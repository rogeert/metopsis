package com.metopsis.core.media.ladder;

import com.metopsis.core.probe.Rational;
import com.metopsis.core.probe.VideoStream;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.VideoCodec;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fits a source into a ladder.
 *
 * <ol>
 *   <li>The source's display size accounts for non-square pixels (anamorphic DVD, HDV).
 *   <li>Each rung's box is fitted preserving aspect ratio and <b>never upscales</b>: a box larger
 *       than the source yields the source's own size.
 *   <li>Identical sizes are collapsed, keeping the smallest box's bitrate budget: a 720p source
 *       gets one 1280×720 rendition at the 720p bitrate, not a second at the 1080p one.
 *   <li>Bitrate scales with the pixel area actually used (a 2.39:1 film needs less than 16:9), with
 *       a floor of half the rung's budget, and with {@link VideoCodec#bitrateFactor()}.
 *   <li>VBV: peak 110 % of the target, buffer 150 % of the peak.
 * </ol>
 */
public final class LadderPlanner {

  static final double MAX_RATE_FACTOR = 1.10;
  static final double BUFFER_FACTOR = 1.50;
  private static final double MIN_AREA_FACTOR = 0.5;

  private LadderPlanner() {}

  /** Renditions for {@code source}, largest first. */
  public static List<VideoRendition> plan(Ladder ladder, VideoStream source, VideoCodec codec) {
    double displayWidth = displayWidth(source);
    double displayHeight = source.height();
    if (displayWidth < 2 || displayHeight < 2) {
      throw new MediaPlanningException("Source has no usable dimensions: " + source.width() + "x" + source.height());
    }
    double fps =
        source
            .frameRate()
            .map(Rational::toDouble)
            .filter(f -> f > 0 && Double.isFinite(f))
            .orElseThrow(() -> new MediaPlanningException("Source frame rate is unknown"));

    // Smallest boxes first, so the first rendition of a given size keeps the smallest budget.
    List<Rung> ascending = ladder.rungs().stream().sorted(Comparator.comparingLong(Rung::boxPixels)).toList();
    Set<String> sizes = new HashSet<>();
    Set<String> taken = new HashSet<>();
    List<VideoRendition> renditions = new ArrayList<>();
    for (Rung rung : ascending) {
      double scale = Math.min(1.0, Math.min(rung.maxWidth() / displayWidth, rung.maxHeight() / displayHeight));
      int width = even(displayWidth * scale);
      int height = even(displayHeight * scale);
      if (!sizes.add(width + "x" + height)) {
        continue;
      }
      double areaFactor = Math.max(MIN_AREA_FACTOR, (double) width * height / rung.boxPixels());
      int bitrate = (int) Math.round(rung.h264BitrateKbps() * areaFactor * codec.bitrateFactor());
      int maxRate = (int) Math.round(bitrate * MAX_RATE_FACTOR);
      int bufferSize = (int) Math.round(maxRate * BUFFER_FACTOR);
      renditions.add(
          new VideoRendition(
              rendition(rung, width, height, taken),
              width,
              height,
              bitrate,
              maxRate,
              bufferSize,
              fps,
              codec.level(width, height, fps, maxRate)));
    }
    renditions.sort(Comparator.comparingInt(VideoRendition::height).reversed());
    return List.copyOf(renditions);
  }

  private static double displayWidth(VideoStream source) {
    return source
        .sampleAspectRatio()
        .filter(sar -> sar.numerator() > 0 && sar.numerator() != sar.denominator())
        .map(sar -> source.width() * sar.toDouble())
        .orElse((double) source.width());
  }

  /** Device names Windows refuses as file or folder names, whatever the case or extension. */
  private static final Pattern WINDOWS_RESERVED = Pattern.compile("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])");

  /**
   * The rendition's folder name ({@code video/720p}). A rendition that fills its rung's box in one
   * dimension takes the rung's name: a 2.39:1 film in the 720p rung is 1280x536 but still "720p",
   * the quality a viewer picks. A smaller native top rung is named by the height it would have in
   * the box's shape: 1600x900 → "900p", a 1600x668 scope film → "900p" too (it is the 900p
   * picture, cropped), so names keep the order of quality. Made safe for every file system and
   * unique ignoring case (Windows and macOS would merge "HD" and "hd").
   */
  private static String rendition(Rung rung, int width, int height, Set<String> taken) {
    boolean fillsBox = width >= even(rung.maxWidth()) || height >= even(rung.maxHeight());
    String base =
        fillsBox
            ? rung.name()
            : Math.max(height, even((double) width * rung.maxHeight() / rung.maxWidth())) + "p";
    String safe = base.strip().replaceAll("[^A-Za-z0-9_-]", "_");
    if (WINDOWS_RESERVED.matcher(safe).matches()) {
      safe = safe + "_";
    }
    String name = safe;
    for (int n = 2; !taken.add(name.toLowerCase(Locale.ROOT)); n++) {
      name = safe + "-" + n;
    }
    return name;
  }

  /** Rounds down to an even number, minimum 2. */
  private static int even(double value) {
    int v = (int) Math.floor(value + 1e-6);
    return Math.max(2, v - (v % 2));
  }
}
