package com.metopsis.cli;

/** Process exit codes, stable for scripts and CI. */
public final class ExitCodes {

  /** Everything succeeded. */
  public static final int OK = 0;
  /** At least one job failed, was skipped or was cancelled. */
  public static final int JOBS_FAILED = 1;
  /** Invalid arguments or job file. */
  public static final int INVALID = 2;
  /** FFmpeg missing, unreadable input, I/O errors. */
  public static final int ENVIRONMENT = 3;
  /** Interrupted (Ctrl+C); running jobs were cancelled. */
  public static final int INTERRUPTED = 130;

  private ExitCodes() {}
}
