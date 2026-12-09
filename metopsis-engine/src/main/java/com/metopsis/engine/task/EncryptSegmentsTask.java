package com.metopsis.engine.task;

import com.metopsis.core.media.packaging.HlsEncryption;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Encrypt the renditions FFmpeg wrote in the clear ({@code SegmentEncryptor}) with the package's key. */
public record EncryptSegmentsTask(UUID kid, Path keyStore, List<Path> directories) implements TaskPayload {

  public static final String TYPE = "encrypt-segments";

  public EncryptSegmentsTask {
    Objects.requireNonNull(kid);
    Objects.requireNonNull(keyStore);
    directories = List.copyOf(directories);
  }

  public HlsEncryption encryption() {
    return new HlsEncryption(kid, keyStore);
  }

  @Override
  public String type() {
    return TYPE;
  }
}
