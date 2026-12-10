package com.metopsis.engine.task;

import com.metopsis.core.media.packaging.HlsEncryption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.UUID;

/**
 * Make the content key of an encrypted package unless the key store has it ({@code
 * ContentKeys}). Carries the key's id and folder only: the key bytes are never in a payload.
 *
 * @param existing the key must already exist (a track added to an encrypted package)
 */
public record WriteKeyTask(UUID kid, Path keyStore, boolean existing) implements TaskPayload {

  public static final String TYPE = "write-key";

  public WriteKeyTask {
    Objects.requireNonNull(kid);
    Objects.requireNonNull(keyStore);
  }

  public HlsEncryption encryption() {
    return new HlsEncryption(kid, keyStore);
  }

  @Override
  public String type() {
    return TYPE;
  }
}
