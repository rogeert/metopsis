package com.metopsis.core.media.packaging;

import java.util.Set;

/**
 * Audio renditions: every selected track becomes AAC-LC.
 *
 * @param languages ISO 639-2 codes to keep (e.g. {@code ita}, {@code eng}); empty keeps all tracks
 */
public record AudioSettings(int bitrateKbps, int channels, int sampleRate, Set<String> languages) {

  public AudioSettings {
    if (bitrateKbps <= 0 || channels <= 0 || sampleRate <= 0) {
      throw new IllegalArgumentException("Invalid audio settings");
    }
    languages = Set.copyOf(languages);
  }

  /** Stereo AAC-LC, 128 kbps, 48 kHz, all tracks. */
  public static AudioSettings defaults() {
    return new AudioSettings(128, 2, 48_000, Set.of());
  }

  public AudioSettings withLanguages(String... codes) {
    return new AudioSettings(bitrateKbps, channels, sampleRate, Set.of(codes));
  }

  public AudioSettings withBitrate(int kbps) {
    return new AudioSettings(kbps, channels, sampleRate, languages);
  }
}
