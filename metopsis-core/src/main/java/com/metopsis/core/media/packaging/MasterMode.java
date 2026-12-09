package com.metopsis.core.media.packaging;

/** What happens to {@code master.m3u8} in the output directory. */
public enum MasterMode {
  /** Write it from the plan: a new package. */
  WRITE,
  /**
   * Add the planned audio or subtitle renditions to the existing one, replacing those with the same
   * folder: a package gains a language without being re-encoded. The master must exist when the
   * step runs.
   */
  MERGE
}
