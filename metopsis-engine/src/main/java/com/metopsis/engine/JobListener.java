package com.metopsis.engine;

/**
 * Receives what happens to jobs; register with {@link JobEngine#subscribe(JobListener)}.
 *
 * <p>Each listener has its own queue and thread: calls to one listener are sequential and in the
 * order the changes happened, and a slow listener (one that writes to a database, say) delays
 * neither the jobs nor the other listeners. Every event carries the complete job snapshot, so
 * saving {@code event.job()} keyed by id, ignoring a {@link Job#version()} older than the saved
 * one, is all a persistent history needs. Exceptions are logged and swallowed.
 *
 * <p>{@link JobEngine#close()} delivers the events of every job it stops before returning.
 */
@FunctionalInterface
public interface JobListener {

  void onEvent(JobEvent event);

  /** A line a job logged; progress-heavy, so the default ignores it. */
  default void onLog(JobId job, JobLogLine line) {}
}
