package com.metopsis.media.packaging;

import java.util.Objects;
import java.util.Optional;

/**
 * A planned audio rendition.
 *
 * @param name directory-safe name, e.g. {@code a_ita}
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
