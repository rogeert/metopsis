package com.metopsis.core.probe;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/** An audio stream. */
public record AudioStream(
    StreamHeader header,
    OptionalInt sampleRate,
    OptionalInt channels,
    Optional<String> channelLayout,
    Optional<String> sampleFormat)
    implements StreamInfo {

  public AudioStream {
    Objects.requireNonNull(header);
    Objects.requireNonNull(sampleRate);
    Objects.requireNonNull(channels);
    Objects.requireNonNull(channelLayout);
    Objects.requireNonNull(sampleFormat);
  }
}
