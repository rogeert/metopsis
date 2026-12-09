package com.metopsis.core.media.internal;

import com.metopsis.core.media.CodecLevel;
import com.metopsis.core.media.MediaPlanningException;
import java.util.List;
import java.util.Locale;

/**
 * One codec's level limits and RFC 6381 codec strings: the lowest level that fits a rendition.
 *
 * <ul>
 *   <li>H.264: ITU-T H.264 Table A-1 (MaxMBPS, MaxFS, MaxBR); High profile allows 1.25× MaxBR.
 *   <li>HEVC: ITU-T H.265 Table A.8/A.9, Main tier (MaxLumaPs, MaxLumaSr, MaxBR).
 *   <li>AV1: AV1 spec Annex A.3, Main tier (MaxPicSize, MaxDisplayRate, MaxBitrate).
 * </ul>
 */
public sealed interface CodecLevelTable permits CodecLevelTable.H264, CodecLevelTable.Hevc, CodecLevelTable.Av1 {

  CodecLevelTable H264_TABLE = new H264();
  CodecLevelTable HEVC_TABLE = new Hevc();
  CodecLevelTable AV1_TABLE = new Av1();

  /** @throws MediaPlanningException if no level fits (e.g. 8K at 120 fps) */
  CodecLevel level(int width, int height, double fps, long maxBitrateKbps);

  private static MediaPlanningException noLevel(String codec, int w, int h, double fps, long kbps) {
    return new MediaPlanningException("No " + codec + " level supports " + w + "x" + h + "@" + fps + " at " + kbps + " kbps");
  }

  /** Limits in 16×16 macroblocks. */
  final class H264 implements CodecLevelTable {
    private record Level(String name, int idc, long maxMbps, long maxFs, long maxBrKbps) {}

    private static final List<Level> LEVELS =
        List.of(
            new Level("3.0", 30, 40_500, 1_620, 10_000),
            new Level("3.1", 31, 108_000, 3_600, 14_000),
            new Level("3.2", 32, 216_000, 5_120, 20_000),
            new Level("4.0", 40, 245_760, 8_192, 20_000),
            new Level("4.1", 41, 245_760, 8_192, 50_000),
            new Level("4.2", 42, 522_240, 8_704, 50_000),
            new Level("5.0", 50, 589_824, 22_080, 135_000),
            new Level("5.1", 51, 983_040, 36_864, 240_000),
            new Level("5.2", 52, 2_073_600, 36_864, 240_000));

    private H264() {}

    @Override
    public CodecLevel level(int width, int height, double fps, long maxBitrateKbps) {
      long frameMbs = ceilDiv(width, 16) * ceilDiv(height, 16);
      double mbps = frameMbs * fps;
      for (Level l : LEVELS) {
        if (frameMbs <= l.maxFs() && mbps <= l.maxMbps() && maxBitrateKbps <= l.maxBrKbps() * 5 / 4) {
          // High profile (0x64), no constraint flags
          return new CodecLevel(l.name(), "avc1.6400" + String.format(Locale.ROOT, "%02X", l.idc()));
        }
      }
      throw noLevel("H.264", width, height, fps, maxBitrateKbps);
    }

    private static long ceilDiv(int a, int b) {
      return (a + b - 1L) / b;
    }
  }

  /** Limits in luma samples. */
  final class Hevc implements CodecLevelTable {
    private record Level(String name, int idc, long maxLumaPs, long maxLumaSr, long maxBrKbps) {}

    private static final List<Level> LEVELS =
        List.of(
            new Level("3", 90, 552_960, 16_588_800, 6_000),
            new Level("3.1", 93, 983_040, 33_177_600, 10_000),
            new Level("4", 120, 2_228_224, 66_846_720, 12_000),
            new Level("4.1", 123, 2_228_224, 133_693_440, 20_000),
            new Level("5", 150, 8_912_896, 267_386_880, 25_000),
            new Level("5.1", 153, 8_912_896, 534_773_760, 40_000),
            new Level("5.2", 156, 8_912_896, 1_069_547_520, 60_000),
            new Level("6", 180, 35_651_584, 1_069_547_520, 60_000),
            new Level("6.1", 183, 35_651_584, 2_139_095_040, 120_000));

    private Hevc() {}

    @Override
    public CodecLevel level(int width, int height, double fps, long maxBitrateKbps) {
      long lumaPs = (long) width * height;
      double lumaSr = lumaPs * fps;
      for (Level l : LEVELS) {
        if (lumaPs <= l.maxLumaPs() && lumaSr <= l.maxLumaSr() && maxBitrateKbps <= l.maxBrKbps()) {
          // Main profile (1), compatibility flags 0x6, Main tier (L), no constraint bytes beyond B0
          return new CodecLevel(l.name(), "hvc1.1.6.L" + l.idc() + ".B0");
        }
      }
      throw noLevel("HEVC", width, height, fps, maxBitrateKbps);
    }
  }

  /** Limits in picture samples. */
  final class Av1 implements CodecLevelTable {
    private record Level(String name, int seqLevelIdx, long maxPicSize, long maxDisplayRate, long maxBrKbps) {}

    private static final List<Level> LEVELS =
        List.of(
            new Level("2.0", 0, 147_456, 4_423_680, 1_500),
            new Level("2.1", 1, 278_784, 8_363_520, 3_000),
            new Level("3.0", 4, 665_856, 19_975_680, 6_000),
            new Level("3.1", 5, 1_065_024, 31_950_720, 10_000),
            new Level("4.0", 8, 2_359_296, 70_778_880, 12_000),
            new Level("4.1", 9, 2_359_296, 141_557_760, 20_000),
            new Level("5.0", 12, 8_912_896, 267_386_880, 30_000),
            new Level("5.1", 13, 8_912_896, 534_773_760, 40_000),
            new Level("5.2", 14, 8_912_896, 1_069_547_520, 60_000),
            new Level("6.0", 16, 35_651_584, 1_069_547_520, 60_000));

    private Av1() {}

    @Override
    public CodecLevel level(int width, int height, double fps, long maxBitrateKbps) {
      long picSize = (long) width * height;
      double displayRate = picSize * fps;
      for (Level l : LEVELS) {
        if (picSize <= l.maxPicSize() && displayRate <= l.maxDisplayRate() && maxBitrateKbps <= l.maxBrKbps()) {
          // Main profile (0), Main tier (M), 8-bit
          return new CodecLevel(l.name(), String.format(Locale.ROOT, "av01.0.%02dM.08", l.seqLevelIdx()));
        }
      }
      throw noLevel("AV1", width, height, fps, maxBitrateKbps);
    }
  }
}
