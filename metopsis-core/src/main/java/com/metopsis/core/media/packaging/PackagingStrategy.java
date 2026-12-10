package com.metopsis.core.media.packaging;

/** How the renditions are produced. Both strategies produce the same files. */
public enum PackagingStrategy {
  /**
   * One FFmpeg process decodes the source once and {@code split}s it into every rendition. Least
   * total CPU/GPU work and segment boundaries aligned by construction; one failure fails the whole
   * ladder and progress is reported for the ladder as a whole.
   */
  SINGLE_PASS,
  /**
   * One FFmpeg process per video rendition and per audio track. Each can be retried, scheduled and
   * reported on its own (and spread over machines by metopsis-jobs), at the cost of decoding the
   * source once per rendition.
   */
  PER_RENDITION
}
