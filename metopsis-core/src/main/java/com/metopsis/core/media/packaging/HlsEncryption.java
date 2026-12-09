package com.metopsis.core.media.packaging;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * AES-128 encryption of a package's audio and video segments (RFC 8216 4.3.2.4). WebVTT subtitles
 * stay clear: players handle encrypted WebVTT poorly.
 *
 * <p>The key itself is never part of a request, a plan or a command line (commands are shown in
 * logs and UIs): it lives in {@code keyStore} as {@code <kid>.key}, made when the package's
 * {@link PackagingStep.WriteKey} step runs ({@link ContentKeys}). FFmpeg writes the renditions in
 * the clear and {@link SegmentEncryptor} encrypts them. The playlists name the key by {@link
 * #keyUri()}, which is not fetchable: the server that delivers the package resolves it (and
 * checks who asks).
 *
 * @param kid the key's id; not secret
 * @param keyStore folder of the keys, outside the folder that is served
 */
public record HlsEncryption(UUID kid, Path keyStore) {

  /** The scheme of {@link #keyUri()}. */
  public static final String KEY_URI_SCHEME = "metopsis-key:";

  public HlsEncryption {
    Objects.requireNonNull(kid, "kid");
    keyStore = Objects.requireNonNull(keyStore, "keyStore").toAbsolutePath().normalize();
  }

  /** A new key id in {@code keyStore}. */
  public static HlsEncryption aes128(Path keyStore) {
    return new HlsEncryption(UUID.randomUUID(), keyStore);
  }

  /** {@code metopsis-key:<kid>}, as the playlists carry it. */
  public String keyUri() {
    return KEY_URI_SCHEME + kid;
  }

  /** The 16 key bytes. */
  public Path keyFile() {
    return keyStore.resolve(kid + ".key");
  }

  /** The key id named by a {@link #keyUri()}, if {@code uri} is one. */
  public static Optional<UUID> kidOf(String uri) {
    if (!uri.startsWith(KEY_URI_SCHEME)) {
      return Optional.empty();
    }
    try {
      return Optional.of(UUID.fromString(uri.substring(KEY_URI_SCHEME.length())));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
