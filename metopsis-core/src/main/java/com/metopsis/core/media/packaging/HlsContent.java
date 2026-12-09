package com.metopsis.core.media.packaging;

/** What a request packages from its source. */
public enum HlsContent {
  /** The ladder: one rendition per rung. */
  VIDEO,
  /** Audio tracks, as AAC renditions. */
  AUDIO,
  /** Text subtitle tracks, as WebVTT renditions. */
  SUBTITLES
}
