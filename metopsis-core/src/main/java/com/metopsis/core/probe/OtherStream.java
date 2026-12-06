package com.metopsis.core.probe;

import java.util.Objects;

/**
 * A data, attachment or unknown stream.
 *
 * @param codecType the type FFprobe reported, e.g. {@code data} or {@code attachment}
 */
public record OtherStream(StreamHeader header, String codecType) implements StreamInfo {

  public OtherStream {
    Objects.requireNonNull(header);
    Objects.requireNonNull(codecType);
  }
}
