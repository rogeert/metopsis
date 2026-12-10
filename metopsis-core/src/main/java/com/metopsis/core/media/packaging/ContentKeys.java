package com.metopsis.core.media.packaging;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Set;

/**
 * Makes the key files of an {@link HlsEncryption}. A key is created once and never replaced: a
 * rerun, or a track added later, must encrypt with the key the existing segments use. Its bytes
 * never leave this class except into the key file, which is written whole (temporary file, then a
 * move that refuses to replace) so a crash never leaves a short key behind.
 */
public final class ContentKeys {

  /** AES-128. */
  public static final int KEY_BYTES = 16;

  private static final SecureRandom RANDOM = new SecureRandom();
  /** Owner and group: nginx reads the keys through the key store's group (deploy/hls-nginx/README). */
  private static final Set<PosixFilePermission> KEY_MODE = PosixFilePermissions.fromString("rw-r-----");

  private ContentKeys() {}

  /**
   * Creates the key unless it exists.
   *
   * @return whether a new key was made
   */
  public static boolean ensure(HlsEncryption encryption) throws IOException {
    Files.createDirectories(encryption.keyStore());
    boolean created = !Files.exists(encryption.keyFile()) && create(encryption.keyFile());
    long size = Files.size(encryption.keyFile());
    if (size != KEY_BYTES) {
      throw new IOException(encryption.keyFile() + " is not an AES-128 key (" + size + " bytes)");
    }
    return created;
  }

  /** For a key that must already exist: a track added to an encrypted package. */
  public static void requireExisting(HlsEncryption encryption) throws IOException {
    if (!Files.isRegularFile(encryption.keyFile())) {
      throw new IOException("the package's key " + encryption.kid() + " is not in the key store " + encryption.keyStore());
    }
    ensure(encryption);
  }

  /** The key's bytes; the caller clears them when done. */
  static byte[] read(HlsEncryption encryption) throws IOException {
    byte[] key = Files.readAllBytes(encryption.keyFile());
    if (key.length != KEY_BYTES) {
      Arrays.fill(key, (byte) 0);
      throw new IOException(encryption.keyFile() + " is not an AES-128 key (" + key.length + " bytes)");
    }
    return key;
  }

  private static boolean create(Path file) throws IOException {
    Path temp = Files.createTempFile(file.getParent(), "." + file.getFileName(), ".tmp");
    byte[] key = new byte[KEY_BYTES];
    try {
      restrict(temp);
      RANDOM.nextBytes(key);
      Files.write(temp, key);
      Files.move(temp, file);
      return true;
    } catch (FileAlreadyExistsException e) {
      // another step made it first: theirs is the key
      return false;
    } finally {
      Arrays.fill(key, (byte) 0);
      Files.deleteIfExists(temp);
    }
  }

  private static void restrict(Path file) throws IOException {
    if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      Files.setPosixFilePermissions(file, KEY_MODE);
    }
  }
}
