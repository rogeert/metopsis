package com.metopsis.core.media.packaging;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.crypto.Cipher;
import javax.crypto.CipherOutputStream;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Publishes the AES-128 encrypted form of a rendition FFmpeg wrote in the clear.
 *
 * <p>FFmpeg 8 refuses to encrypt fMP4 HLS ("Encrypted fmp4 not yet supported"), so with
 * encryption every audio and video rendition is written to {@value PackageLayout#CLEAR_FOLDER}
 * inside its folder, and this step makes the real rendition from it (RFC 8216 4.3.2.4):
 *
 * <ul>
 *   <li>each media segment, encrypted whole with AES-128-CBC and PKCS#7 padding, the IV being the
 *       segment's media sequence number (the default when {@code EXT-X-KEY} has no {@code IV});
 *   <li>the fMP4 initialization section copied in the clear: the {@code EXT-X-KEY} goes after the
 *       {@code EXT-X-MAP}, so it does not apply to it (it holds no media);
 *   <li>the playlist, last, so a reader never sees it before its segments; then the clear folder
 *       is deleted.
 * </ul>
 *
 * <p>Encrypting the same clear files with the same key always gives the same bytes, so a retry
 * after a crash just redoes the work. Once the clear folder is gone and the playlist carries the
 * key, the step has nothing left to do.
 */
public final class SegmentEncryptor {

  private static final Pattern MAP_URI = Pattern.compile("URI=\"([^\"]+)\"");
  private static final String KEY_TAG = "#EXT-X-KEY:";
  private static final String TRASH_FOLDER = ".clear-deleting";

  private SegmentEncryptor() {}

  /** Encrypts every rendition folder in {@code directories}. */
  public static void encrypt(HlsEncryption encryption, List<Path> directories) throws IOException {
    byte[] key = ContentKeys.read(encryption);
    try {
      for (Path dir : directories) {
        encrypt(encryption, key, dir);
      }
    } finally {
      Arrays.fill(key, (byte) 0);
    }
  }

  private static void encrypt(HlsEncryption encryption, byte[] key, Path dir) throws IOException {
    Path clear = dir.resolve(PackageLayout.CLEAR_FOLDER);
    Path playlist = dir.resolve(PackageLayout.MEDIA_PLAYLIST);
    Path trash = dir.resolve(TRASH_FOLDER);
    if (Files.isDirectory(trash)) {
      deleteTree(trash); // a crash while deleting the clear files of an earlier run
    }
    if (!Files.isDirectory(clear)) {
      if (Files.isRegularFile(playlist) && Files.readString(playlist, StandardCharsets.UTF_8).contains(KEY_TAG)) {
        return;
      }
      throw new IOException("no clear rendition to encrypt in " + clear);
    }
    String keyTag = KEY_TAG + "METHOD=AES-128,URI=\"" + encryption.keyUri() + "\"";
    StringBuilder out = new StringBuilder();
    long sequence = 0;
    boolean keyWritten = false;
    for (String line : Files.readString(clear.resolve(PackageLayout.MEDIA_PLAYLIST), StandardCharsets.UTF_8).split("\r?\n", -1)) {
      if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
        sequence = Long.parseLong(line.substring(line.indexOf(':') + 1).strip());
      } else if (line.startsWith(KEY_TAG)) {
        throw new IOException(clear + " is already encrypted");
      } else if (line.startsWith("#EXT-X-BYTERANGE") || (line.startsWith("#EXT-X-MAP:") && line.contains("BYTERANGE="))) {
        // whole-file encryption pads every segment, so byte ranges into one file would be wrong
        throw new IOException("byte-range segments cannot be encrypted: " + clear);
      }
      if (line.startsWith("#EXT-X-MAP:")) {
        copyClear(clear, dir, mapUri(line));
        out.append(line).append('\n').append(keyTag).append('\n');
        keyWritten = true;
        continue;
      }
      if (line.startsWith("#EXTINF") && !keyWritten) {
        out.append(keyTag).append('\n');
        keyWritten = true;
      } else if (!line.isBlank() && !line.startsWith("#")) {
        encryptSegment(key, sequence++, clear.resolve(plainName(line)), dir.resolve(line));
      }
      out.append(line).append('\n');
    }
    // split leaves one empty string after the final newline
    MasterPlaylistFiles.write(playlist, out.substring(0, out.length() - 1));
    // one atomic move first, so a crash while deleting never leaves a half-deleted clear folder
    // that a retry would try to encrypt again
    Files.move(clear, trash, StandardCopyOption.ATOMIC_MOVE);
    deleteTree(trash);
  }

  /** The IV of a segment: its media sequence number, big-endian in 16 bytes (RFC 8216 5.2). */
  static byte[] iv(long sequence) {
    return ByteBuffer.allocate(16).putLong(8, sequence).array();
  }

  private static void encryptSegment(byte[] key, long sequence, Path from, Path to) throws IOException {
    Cipher cipher;
    try {
      cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
      cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv(sequence)));
    } catch (GeneralSecurityException e) {
      throw new IOException("AES-128-CBC is not available", e);
    }
    publish(to, temp -> {
      try (InputStream in = Files.newInputStream(from);
          OutputStream os = new CipherOutputStream(Files.newOutputStream(temp), cipher)) {
        in.transferTo(os);
      }
    });
  }

  private static void copyClear(Path clear, Path dir, String name) throws IOException {
    Path from = clear.resolve(plainName(name));
    publish(dir.resolve(name), temp -> Files.copy(from, temp, StandardCopyOption.REPLACE_EXISTING));
  }

  private interface Writer {
    void write(Path temp) throws IOException;
  }

  private static void publish(Path target, Writer writer) throws IOException {
    Path temp = Files.createTempFile(target.getParent(), "." + target.getFileName(), ".tmp");
    try {
      writer.write(temp);
      try {
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(temp);
    }
  }

  private static String mapUri(String line) throws IOException {
    Matcher m = MAP_URI.matcher(line);
    if (!m.find()) {
      throw new IOException("EXT-X-MAP without a URI: " + line);
    }
    return m.group(1);
  }

  /** FFmpeg writes bare file names; anything else would read or write outside the folder. */
  private static String plainName(String uri) throws IOException {
    if (uri.isBlank() || uri.contains("/") || uri.contains("\\") || uri.startsWith(".")) {
      throw new IOException("unexpected segment URI '" + uri + "'");
    }
    return uri;
  }

  private static void deleteTree(Path dir) throws IOException {
    try (Stream<Path> paths = Files.walk(dir)) {
      for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(p);
      }
    }
  }
}
