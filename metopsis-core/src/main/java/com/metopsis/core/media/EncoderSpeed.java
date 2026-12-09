package com.metopsis.core.media;

/** Speed/quality trade-off, mapped by each hardware profile onto its encoder's presets. */
public enum EncoderSpeed {
  /** Fastest presets: previews, live-ish turnaround. */
  FAST,
  /** Default: good quality at reasonable cost. */
  BALANCED,
  /** Slow presets: best compression for a catalogue encoded once and watched many times. */
  QUALITY
}
