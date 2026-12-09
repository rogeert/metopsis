package com.metopsis.core.media.packaging;

/** HLS segment container. */
public enum SegmentFormat {
  /** CMAF / fragmented MP4: required for HEVC and AV1 in HLS, shareable with DASH. */
  FMP4("fmp4", "m4s"),
  /** MPEG-TS: maximum legacy compatibility, H.264 only in practice. */
  MPEG_TS("mpegts", "ts");

  private final String ffmpegName;
  private final String extension;

  SegmentFormat(String ffmpegName, String extension) {
    this.ffmpegName = ffmpegName;
    this.extension = extension;
  }

  public String ffmpegName() {
    return ffmpegName;
  }

  public String extension() {
    return extension;
  }
}
