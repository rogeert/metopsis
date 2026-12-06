package com.metopsis.jobs.spec.codec;

import java.util.Objects;

/**
 * A payload as stored: its type and a JSON document. A SQL store keeps these in two columns.
 *
 * @param type {@link com.metopsis.jobs.task.TaskPayload#type()}
 */
public record EncodedPayload(String type, String json) {

  public EncodedPayload {
    Objects.requireNonNull(type);
    Objects.requireNonNull(json);
  }
}
