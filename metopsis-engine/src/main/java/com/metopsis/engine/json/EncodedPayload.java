package com.metopsis.engine.json;

import java.util.Objects;

/**
 * A payload as stored: its type and a JSON document. A SQL store keeps these in two columns.
 *
 * @param type {@link com.metopsis.engine.task.TaskPayload#type()}
 */
public record EncodedPayload(String type, String json) {

  public EncodedPayload {
    Objects.requireNonNull(type);
    Objects.requireNonNull(json);
  }
}
