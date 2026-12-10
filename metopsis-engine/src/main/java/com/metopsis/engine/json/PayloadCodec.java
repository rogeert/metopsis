package com.metopsis.engine.json;

import com.metopsis.engine.task.TaskPayload;

/**
 * Converts task payloads to and from a storable form: the REST views use it, and so can a {@link
 * com.metopsis.engine.JobListener} that saves jobs to a database.
 */
public interface PayloadCodec {

  EncodedPayload encode(TaskPayload payload);

  /** @throws IllegalArgumentException for an unknown type or malformed document */
  TaskPayload decode(EncodedPayload encoded);
}
