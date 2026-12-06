package com.metopsis.core.probe;

/**
 * A probed stream. Sealed, so stream handling can be an exhaustive {@code switch}:
 *
 * <pre>{@code
 * switch (stream) {
 *   case VideoStream v -> ...;
 *   case AudioStream a -> ...;
 *   case SubtitleStream s -> ...;
 *   case OtherStream o -> ...;
 * }
 * }</pre>
 */
public sealed interface StreamInfo permits VideoStream, AudioStream, SubtitleStream, OtherStream {

  StreamHeader header();

  default int index() {
    return header().index();
  }
}
