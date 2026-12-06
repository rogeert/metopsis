package com.metopsis.core.probe;

import java.util.Objects;
import java.util.Set;

/** A subtitle stream. */
public record SubtitleStream(StreamHeader header) implements StreamInfo {

  private static final Set<String> TEXT_CODECS =
      Set.of("subrip", "srt", "ass", "ssa", "webvtt", "mov_text", "text", "subviewer", "microdvd");

  public SubtitleStream {
    Objects.requireNonNull(header);
  }

  /**
   * Whether the subtitles are text and can be converted to WebVTT. Bitmap formats (PGS, VobSub,
   * DVB) would need OCR.
   */
  public boolean isTextBased() {
    return header.codecName().map(TEXT_CODECS::contains).orElse(false);
  }
}
