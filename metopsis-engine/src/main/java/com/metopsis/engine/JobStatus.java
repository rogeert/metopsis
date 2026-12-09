package com.metopsis.engine;

/**
 * Lifecycle of a job.
 *
 * <pre>
 *  WAITING ──deps succeeded──▶ QUEUED ──claimed──▶ RUNNING ──▶ SUCCEEDED
 *     │                          ▲  │                 │ ├──▶ FAILED ──(dependents)──▶ SKIPPED
 *     │                          │  │                 │ └──▶ CANCELLED
 *     │                          └──┼── retry/backoff ┘
 *     └──── dep failed/cancelled ───┴──▶ SKIPPED / CANCELLED
 * </pre>
 */
public enum JobStatus {
  /** Waiting for dependencies. */
  WAITING,
  /** Ready to run (possibly not before a retry backoff). */
  QUEUED,
  RUNNING,
  SUCCEEDED,
  /** Failed and out of retries. */
  FAILED,
  CANCELLED,
  /** Not run because a dependency failed or was cancelled. */
  SKIPPED;

  public boolean isTerminal() {
    return this == SUCCEEDED || this == FAILED || this == CANCELLED || this == SKIPPED;
  }
}
