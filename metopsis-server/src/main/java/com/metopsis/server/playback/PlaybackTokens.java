package com.metopsis.server.playback;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The playback token format shared with the nginx module ({@code deploy/hls-nginx/njs/hls_secure.js};
 * {@code deploy/hls-nginx/test-vectors.json} keeps the two identical).
 *
 * <pre>
 * token     = base32(nonce[12] || ciphertext || tag[16])       Crockford alphabet, upper case
 * plaintext = 0x01 | exp (uint32, big-endian) | ipLength (uint8) | ip (ASCII) | path (UTF-8)
 * aad       = "&lt;prefix&gt;/&lt;contentId&gt;/&lt;type&gt;"
 * </pre>
 *
 * <p>AES-256-GCM, so a token is unreadable (no path or name shows) and cannot be altered, and the
 * associated data binds it to the URL it was issued for. Metopsis issues master tokens; nginx
 * issues the rest from them.
 */
public final class PlaybackTokens {

  /** URL types; a token works for its own only. */
  public enum Type {
    MASTER,
    PLAYLIST,
    INIT,
    SEGMENT,
    KEY;

    public String segment() {
      return name().toLowerCase(java.util.Locale.ROOT);
    }
  }

  /** {@code prefix} and {@code contentId} as nginx's route accepts them. */
  public static final Pattern PREFIX = Pattern.compile("[a-z][a-z0-9-]{0,15}");
  public static final Pattern CONTENT_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

  private static final byte VERSION = 1;
  private static final int NONCE_BYTES = 12;
  private static final int TAG_BITS = 128;
  private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
  private static final SecureRandom RANDOM = new SecureRandom();

  /** Where a token is used: {@code /<prefix>/<contentId>/<type>/<token>}. */
  public record Route(String prefix, String contentId, Type type) {
    public Route {
      if (!PREFIX.matcher(prefix).matches()) {
        throw new IllegalArgumentException("prefix must match " + PREFIX + ": " + prefix);
      }
      if (!CONTENT_ID.matcher(contentId).matches()) {
        throw new IllegalArgumentException("content id must be 1-64 letters, digits, - or _: " + contentId);
      }
      Objects.requireNonNull(type);
    }

    String associatedData() {
      return prefix + "/" + contentId + "/" + type.segment();
    }

    /** The URL path of {@code token} on this route. */
    public String path(String token) {
      return "/" + associatedData() + "/" + token;
    }
  }

  /**
   * What a token grants.
   *
   * @param path relative to the media root ({@code key}: the key id)
   * @param ip the only client address it works from; empty for any
   */
  public record Claims(String path, Instant expires, Optional<String> ip) {
    public Claims {
      Objects.requireNonNull(path);
      Objects.requireNonNull(ip);
      long seconds = expires.getEpochSecond();
      if (seconds < 0 || seconds > 0xFFFFFFFFL) {
        throw new IllegalArgumentException("expiry out of range: " + expires);
      }
      if (ip.isPresent() && ip.get().length() > 255) {
        throw new IllegalArgumentException("ip too long");
      }
    }
  }

  private final SecretKey key;

  /** @param key 32 bytes */
  public PlaybackTokens(byte[] key) {
    if (key.length != 32) {
      throw new IllegalArgumentException("the playback token key must be 32 bytes, got " + key.length);
    }
    this.key = new SecretKeySpec(key.clone(), "AES");
  }

  public String seal(Route route, Claims claims) {
    byte[] nonce = new byte[NONCE_BYTES];
    RANDOM.nextBytes(nonce);
    return seal(route, claims, nonce);
  }

  /** With a given nonce: test vectors only. A nonce must never be reused under one key. */
  String seal(Route route, Claims claims, byte[] nonce) {
    byte[] ip = claims.ip().orElse("").getBytes(StandardCharsets.US_ASCII);
    byte[] path = claims.path().getBytes(StandardCharsets.UTF_8);
    ByteBuffer plain = ByteBuffer.allocate(6 + ip.length + path.length);
    plain.put(VERSION).putInt((int) claims.expires().getEpochSecond()).put((byte) ip.length).put(ip).put(path);
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
      cipher.updateAAD(route.associatedData().getBytes(StandardCharsets.UTF_8));
      byte[] sealed = cipher.doFinal(plain.array());
      ByteArrayOutputStream token = new ByteArrayOutputStream(NONCE_BYTES + sealed.length);
      token.writeBytes(nonce);
      token.writeBytes(sealed);
      return base32(token.toByteArray());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("AES-GCM is not available", e);
    }
  }

  /** The claims of {@code token} on {@code route}, whether expired or not; empty when it is not one. */
  public Optional<Claims> open(Route route, String token) {
    byte[] bytes = unbase32(token);
    if (bytes == null || bytes.length < NONCE_BYTES + TAG_BITS / 8 + 6) {
      return Optional.empty();
    }
    byte[] plain;
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, bytes, 0, NONCE_BYTES));
      cipher.updateAAD(route.associatedData().getBytes(StandardCharsets.UTF_8));
      plain = cipher.doFinal(bytes, NONCE_BYTES, bytes.length - NONCE_BYTES);
    } catch (GeneralSecurityException e) {
      return Optional.empty();
    }
    int ipLength = plain[5] & 0xFF;
    if (plain[0] != VERSION || 6 + ipLength > plain.length) {
      return Optional.empty();
    }
    long exp = ByteBuffer.wrap(plain, 1, 4).getInt() & 0xFFFFFFFFL;
    String ip = new String(plain, 6, ipLength, StandardCharsets.US_ASCII);
    String path = new String(Arrays.copyOfRange(plain, 6 + ipLength, plain.length), StandardCharsets.UTF_8);
    return Optional.of(new Claims(path, Instant.ofEpochSecond(exp), ip.isEmpty() ? Optional.empty() : Optional.of(ip)));
  }

  static String base32(byte[] bytes) {
    StringBuilder out = new StringBuilder((bytes.length * 8 + 4) / 5);
    int buffer = 0;
    int bits = 0;
    for (byte b : bytes) {
      buffer = (buffer << 8) | (b & 0xFF);
      bits += 8;
      while (bits >= 5) {
        out.append(ALPHABET.charAt((buffer >>> (bits - 5)) & 31));
        bits -= 5;
      }
      buffer &= (1 << bits) - 1;
    }
    if (bits > 0) {
      out.append(ALPHABET.charAt((buffer << (5 - bits)) & 31));
    }
    return out.toString();
  }

  static byte[] unbase32(String text) {
    ByteArrayOutputStream out = new ByteArrayOutputStream(text.length() * 5 / 8);
    int buffer = 0;
    int bits = 0;
    for (int i = 0; i < text.length(); i++) {
      int v = ALPHABET.indexOf(Character.toUpperCase(text.charAt(i)));
      if (v < 0) {
        return null;
      }
      buffer = (buffer << 5) | v;
      bits += 5;
      if (bits >= 8) {
        out.write((buffer >>> (bits - 8)) & 0xFF);
        bits -= 8;
      }
      buffer &= (1 << bits) - 1;
    }
    return out.toByteArray();
  }
}
