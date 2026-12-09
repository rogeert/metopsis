package com.metopsis.core.media.internal;

import com.metopsis.core.media.CodecLevel;
import com.metopsis.core.media.MediaPlanningException;
import java.util.List;
import java.util.Locale;

/**
 * Level tables and RFC 6381 codec strings.
 *
 * <ul>
 *   <li>H.264: ITU-T H.264 Table A-1 (MaxMBPS, MaxFS, MaxBR); High profile allows 1.25× MaxBR.
 *   <li>HEVC: ITU-T H.265 Table A.8/A.9, Main tier (MaxLumaPs, MaxLumaSr, MaxBR).
 *   <li>AV1: AV1 spec Annex A.3, Main tier (MaxPicSize, MaxDisplayRate, MaxBitrate).
 * </ul>
 */
public final class CodecLevels {

  private CodecLevels() {}

  private record H264Level(String name, int idc, long maxMbps, long maxFs, long maxBrKbps) {}

  private static final List<H264Level> H264 =
      List.of(
          new H264Level("3.0", 30, 40_500, 1_620, 10_000),
          new H264Level("3.1", 31, 108_000, 3_600, 14_000),
          new H264Level("3.2", 32, 216_000, 5_120, 20_000),
          new H264Level("4.0", 40, 245_760, 8_192, 20_000),
          new H264Level("4.1", 41, 245_760, 8_192, 50_000),
          new H264Level("4.2", 42, 522_240, 8_704, 50_000),
          new H264Level("5.0", 50, 589_824, 22_080, 135_000),
          new H264Level("5.1", 51, 983_040, 36_864, 240_000),
          new H264Level("5.2", 52, 2_073_600, 36_864, 240_000));

  private record HevcLevel(String name, int idc, long maxLumaPs, long maxLumaSr, long maxBrKbps) {}

  private static final List<HevcLevel> HEVC =
      List.of(
          new HevcLevel("3", 90, 552_960, 16_588_800, 6_000),
          new HevcLevel("3.1", 93, 983_040, 33_177_600, 10_000),
          new HevcLevel("4", 120, 2_228_224, 66_846_720, 12_000),
          new HevcLevel("4.1", 123, 2_228_224, 133_693_440, 20_000),
          new HevcLevel("5", 150, 8_912_896, 267_386_880, 25_000),
          new HevcLevel("5.1", 153, 8_912_896, 534_773_760, 40_000),
          new HevcLevel("5.2", 156, 8_912_896, 1_069_547_520, 60_000),
          new HevcLevel("6", 180, 35_651_584, 1_069_547_520, 60_000),
          new HevcLevel("6.1", 183, 35_651_584, 2_139_095_040, 120_000));

  private record Av1Level(String name, int seqLevelIdx, long maxPicSize, long maxDisplayRate, long maxBrKbps) {}

  private static final List<Av1Level> AV1 =
      List.of(
          new Av1Level("2.0", 0, 147_456, 4_423_680, 1_500),
          new Av1Level("2.1", 1, 278_784, 8_363_520, 3_000),
          new Av1Level("3.0", 4, 665_856, 19_975_680, 6_000),
          new Av1Level("3.1", 5, 1_065_024, 31_950_720, 10_000),
          new Av1Level("4.0", 8, 2_359_296, 70_778_880, 12_000),
          new Av1Level("4.1", 9, 2_359_296, 141_557_760, 20_000),
          new Av1Level("5.0", 12, 8_912_896, 267_386_880, 30_000),
          new Av1Level("5.1", 13, 8_912_896, 534_773_760, 40_000),
          new Av1Level("5.2", 14, 8_912_896, 1_069_547_520, 60_000),
          new Av1Level("6.0", 16, 35_651_584, 1_069_547_520, 60_000));

  public static CodecLevel h264(int width, int height, double fps, long maxBitrateKbps) {
    long frameMbs = ceilDiv(width, 16) * ceilDiv(height, 16);
    double mbps = frameMbs * fps;
    for (H264Level l : H264) {
      if (frameMbs <= l.maxFs() && mbps <= l.maxMbps() && maxBitrateKbps <= l.maxBrKbps() * 5 / 4) {
        // High profile (0x64), no constraint flags
        return new CodecLevel(l.name(), "avc1.6400" + hex(l.idc()));
      }
    }
    throw noLevel("H.264", width, height, fps, maxBitrateKbps);
  }

  public static CodecLevel hevc(int width, int height, double fps, long maxBitrateKbps) {
    long lumaPs = (long) width * height;
    double lumaSr = lumaPs * fps;
    for (HevcLevel l : HEVC) {
      if (lumaPs <= l.maxLumaPs() && lumaSr <= l.maxLumaSr() && maxBitrateKbps <= l.maxBrKbps()) {
        // Main profile (1), compatibility flags 0x6, Main tier (L), no constraint bytes beyond B0
        return new CodecLevel(l.name(), "hvc1.1.6.L" + l.idc() + ".B0");
      }
    }
    throw noLevel("HEVC", width, height, fps, maxBitrateKbps);
  }

  public static CodecLevel av1(int width, int height, double fps, long maxBitrateKbps) {
    long picSize = (long) width * height;
    double displayRate = picSize * fps;
    for (Av1Level l : AV1) {
      if (picSize <= l.maxPicSize() && displayRate <= l.maxDisplayRate() && maxBitrateKbps <= l.maxBrKbps()) {
        // Main profile (0), Main tier (M), 8-bit
        return new CodecLevel(l.name(), String.format(Locale.ROOT, "av01.0.%02dM.08", l.seqLevelIdx()));
      }
    }
    throw noLevel("AV1", width, height, fps, maxBitrateKbps);
  }

  private static long ceilDiv(int a, int b) {
    return (a + b - 1L) / b;
  }

  private static String hex(int value) {
    return String.format(Locale.ROOT, "%02X", value);
  }

  private static MediaPlanningException noLevel(String codec, int w, int h, double fps, long kbps) {
    return new MediaPlanningException(
        "No " + codec + " level supports " + w + "x" + h + "@" + fps + " at " + kbps + " kbps");
  }
}
