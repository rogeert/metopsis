package com.metopsis.core.media;

import com.metopsis.core.media.internal.CodecLevels;

/**
 * Target video codec families. Encoder names are chosen by the {@link
 * com.metopsis.core.media.hardware.HardwareProfile}.
 */
public enum VideoCodec {
  /** H.264 High profile. Universally playable; the reference for ladder bitrates. */
  H264(1.0),
  /** HEVC Main profile, tagged {@code hvc1} as Apple devices require. */
  HEVC(0.6),
  /** AV1 Main profile. */
  AV1(0.5);

  private final double bitrateFactor;

  VideoCodec(double bitrateFactor) {
    this.bitrateFactor = bitrateFactor;
  }

  /**
   * Bitrate relative to H.264 at similar perceived quality. A rule of thumb used to derive ladders,
   * not a promise; tune per content.
   */
  public double bitrateFactor() {
    return bitrateFactor;
  }

  /**
   * The lowest level whose limits accommodate the rendition, with its RFC 6381 codec string.
   *
   * @throws MediaPlanningException if no level fits (e.g. 8K at 120 fps)
   */
  public CodecLevel level(int width, int height, double frameRate, long maxBitrateKbps) {
    return switch (this) {
      case H264 -> CodecLevels.h264(width, height, frameRate, maxBitrateKbps);
      case HEVC -> CodecLevels.hevc(width, height, frameRate, maxBitrateKbps);
      case AV1 -> CodecLevels.av1(width, height, frameRate, maxBitrateKbps);
    };
  }
}
