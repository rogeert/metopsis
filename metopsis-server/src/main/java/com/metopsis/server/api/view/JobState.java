package com.metopsis.server.api.view;

/** Lifecycle of a job, as the engine reports it. */
public enum JobState {
  /** Waiting for dependencies. */
  WAITING,
  /** Ready, waiting for a pool permit (or a retry backoff). */
  QUEUED,
  RUNNING,
  SUCCEEDED,
  FAILED,
  CANCELLED,
  /** Not run because a dependency did not succeed. */
  SKIPPED;

  public boolean isTerminal() {
    return this == SUCCEEDED || this == FAILED || this == CANCELLED || this == SKIPPED;
  }
}
