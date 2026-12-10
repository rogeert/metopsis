package com.metopsis.core.media;

import java.util.Objects;

/**
 * A codec level.
 *
 * @param name level as written in specifications and encoder options, e.g. {@code 4.0}
 * @param codecs RFC 6381 codec string for HLS {@code CODECS}, e.g. {@code avc1.640028}
 */
public record CodecLevel(String name, String codecs) {

  public CodecLevel {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(codecs, "codecs");
  }
}
