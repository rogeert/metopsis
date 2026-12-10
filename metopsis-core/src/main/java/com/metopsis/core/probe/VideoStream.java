package com.metopsis.core.probe;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * A video stream.
 *
 * @param averageFrameRate average frame rate; for VFR sources this differs from {@code realFrameRate}
 * @param realFrameRate lowest frame rate that can represent all timestamps ({@code r_frame_rate})
 * @param colorTransfer transfer characteristic, e.g. {@code smpte2084} (PQ) or {@code arib-std-b67} (HLG)
 */
public record VideoStream(
    StreamHeader header,
    int width,
    int height,
    Optional<String> pixelFormat,
    Optional<Rational> averageFrameRate,
    Optional<Rational> realFrameRate,
    Optional<Rational> sampleAspectRatio,
    Optional<Rational> displayAspectRatio,
    Optional<String> fieldOrder,
    Optional<String> colorSpace,
    Optional<String> colorTransfer,
    Optional<String> colorPrimaries,
    Optional<String> colorRange,
    OptionalInt bitsPerRawSample)
    implements StreamInfo {

  public VideoStream {
    Objects.requireNonNull(header);
    Objects.requireNonNull(pixelFormat);
    Objects.requireNonNull(averageFrameRate);
    Objects.requireNonNull(realFrameRate);
    Objects.requireNonNull(sampleAspectRatio);
    Objects.requireNonNull(displayAspectRatio);
    Objects.requireNonNull(fieldOrder);
    Objects.requireNonNull(colorSpace);
    Objects.requireNonNull(colorTransfer);
    Objects.requireNonNull(colorPrimaries);
    Objects.requireNonNull(colorRange);
    Objects.requireNonNull(bitsPerRawSample);
  }

  /** Cover art / thumbnails embedded as a video stream. */
  public boolean isAttachedPicture() {
    return header.dispositions().contains("attached_pic");
  }

  /** PQ or HLG transfer: needs tone-mapping for SDR renditions. */
  public boolean isHdr() {
    return colorTransfer.filter(t -> t.equals("smpte2084") || t.equals("arib-std-b67")).isPresent();
  }

  public boolean isInterlaced() {
    return fieldOrder.filter(f -> !f.equals("progressive") && !f.equals("unknown")).isPresent();
  }

  /** Frame rate to plan GOPs with: average if known, otherwise the real frame rate. */
  public Optional<Rational> frameRate() {
    return averageFrameRate.or(() -> realFrameRate);
  }
}
