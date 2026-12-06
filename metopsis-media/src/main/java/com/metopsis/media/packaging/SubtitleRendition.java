package com.metopsis.media.packaging;

import java.util.Objects;
import java.util.Optional;

/**
 * A planned WebVTT subtitle rendition.
 *
 * @param name directory-safe name, e.g. {@code it} or {@code it-forced} (folder {@code sub/it})
 * @param streamIndex absolute index of the source stream
 * @param forced forced-narrative track (foreign dialogue only)
 */
public record SubtitleRendition(
    String name, int streamIndex, Optional<String> language, String displayName, boolean forced) {

  public SubtitleRendition {
    Objects.requireNonNull(name);
    Objects.requireNonNull(language);
    Objects.requireNonNull(displayName);
  }
}
