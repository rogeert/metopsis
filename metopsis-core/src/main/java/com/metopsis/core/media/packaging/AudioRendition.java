package com.metopsis.core.media.packaging;

import java.util.Objects;
import java.util.Optional;

/**
 * A planned audio rendition.
 *
 * @param name directory-safe name: the ISO 639-1 language, e.g. {@code it} (folder {@code audio/it})
 * @param streamIndex absolute index of the source stream
 * @param language RFC 5646 tag for HLS, e.g. {@code it}
 * @param displayName shown in player menus, e.g. {@code Italian}
 */
public record AudioRendition(
    String name, int streamIndex, Optional<String> language, String displayName, boolean isDefault) {

  public AudioRendition {
    Objects.requireNonNull(name);
    Objects.requireNonNull(language);
    Objects.requireNonNull(displayName);
  }
}
