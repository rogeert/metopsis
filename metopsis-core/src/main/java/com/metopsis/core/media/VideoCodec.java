package com.metopsis.core.media;

import com.metopsis.core.media.internal.CodecLevelTable;

/**
 * Target video codec families. Encoder names are chosen by the {@link
 * com.metopsis.core.media.hardware.HardwareProfile}; hardware encoders are named {@code
 * <prefix>_<api>} ({@code hevc_nvenc}, {@code av1_qsv}).
 */
public enum VideoCodec {
  /** H.264 High profile. Universally playable; the reference for ladder bitrates. */
  H264(1.0, "h264", CodecLevelTable.H264_TABLE),
  /** HEVC Main profile, tagged {@code hvc1} as Apple devices require. */
  HEVC(0.6, "hevc", CodecLevelTable.HEVC_TABLE),
  /** AV1 Main profile. */
  AV1(0.5, "av1", CodecLevelTable.AV1_TABLE);

  private final double bitrateFactor;
  private final String encoderPrefix;
  private final CodecLevelTable levels;

  VideoCodec(double bitrateFactor, String encoderPrefix, CodecLevelTable levels) {
    this.bitrateFactor = bitrateFactor;
    this.encoderPrefix = encoderPrefix;
    this.levels = levels;
  }

  /**
   * Bitrate relative to H.264 at similar perceived quality. A rule of thumb used to derive ladders,
   * not a promise; tune per content.
   */
  public double bitrateFactor() {
    return bitrateFactor;
  }

  /** The encoder of a hardware API: {@code H264.hardwareEncoder("nvenc")} is {@code h264_nvenc}. */
  public String hardwareEncoder(String api) {
    return encoderPrefix + "_" + api;
  }

  /**
   * The lowest level whose limits accommodate the rendition, with its RFC 6381 codec string.
   *
   * @throws MediaPlanningException if no level fits (e.g. 8K at 120 fps)
   */
  public CodecLevel level(int width, int height, double frameRate, long maxBitrateKbps) {
    return levels.level(width, height, frameRate, maxBitrateKbps);
  }
}
