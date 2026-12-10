package com.metopsis.core.hls;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * An {@code EXT-X-SESSION-KEY} of a master playlist (RFC 8216 4.3.4.5): the key the media playlists
 * use, announced up front so players can load it before the first segment. Packagers that encrypt
 * also use it to find the key of a package they add tracks to.
 *
 * @param method {@code AES-128} or {@code SAMPLE-AES}; {@code NONE} is not allowed in a session key
 * @param uri where the key is fetched from
 * @param iv the {@code 0x}-prefixed initialization vector, when it is not the segment's sequence
 *     number
 * @param keyFormat {@code KEYFORMAT}, when it is not {@code identity}
 */
public record SessionKey(String method, String uri, Optional<String> iv, Optional<String> keyFormat) {

  private static final Set<String> METHODS = Set.of("AES-128", "SAMPLE-AES");

  public SessionKey {
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(uri, "uri");
    Objects.requireNonNull(iv, "iv");
    Objects.requireNonNull(keyFormat, "keyFormat");
    if (!METHODS.contains(method)) {
      throw new IllegalArgumentException("EXT-X-SESSION-KEY METHOD must be AES-128 or SAMPLE-AES, not " + method);
    }
    if (uri.isBlank()) {
      throw new IllegalArgumentException("EXT-X-SESSION-KEY needs a URI");
    }
  }

  /** An AES-128 key at {@code uri}, IV from the segment sequence number. */
  public static SessionKey aes128(String uri) {
    return new SessionKey("AES-128", uri, Optional.empty(), Optional.empty());
  }
}
