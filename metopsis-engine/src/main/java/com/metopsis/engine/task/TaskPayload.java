package com.metopsis.engine.task;

/**
 * What a job runs, as data. Implementations are immutable records so they can be stored, sent to
 * another worker and shown in a UI; behaviour lives in the matching {@link TaskHandler}.
 */
public interface TaskPayload {

  /** Stable type name used in job files, wire formats and logs, e.g. {@code ffmpeg}. */
  String type();
}
