package com.metopsis.engine.json;

import com.metopsis.engine.task.TaskPayload;

/**
 * Converts task payloads to and from a storable form. Persistent {@link
 * com.metopsis.engine.store.JobStore}s use it; the in-memory store keeps objects as they are.
 */
public interface PayloadCodec {

  EncodedPayload encode(TaskPayload payload);

  /** @throws IllegalArgumentException for an unknown type or malformed document */
  TaskPayload decode(EncodedPayload encoded);
}
