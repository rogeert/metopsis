package com.metopsis.jobs.spec.codec;

import com.metopsis.jobs.task.TaskPayload;

/**
 * Converts task payloads to and from a storable form. Persistent {@link
 * com.metopsis.jobs.store.JobStore}s use it; the in-memory store keeps objects as they are.
 */
public interface PayloadCodec {

  EncodedPayload encode(TaskPayload payload);

  /** @throws IllegalArgumentException for an unknown type or malformed document */
  TaskPayload decode(EncodedPayload encoded);
}
