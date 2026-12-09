package com.metopsis.server.api.view;

import java.util.Map;
import java.util.Objects;

/**
 * What a job runs.
 *
 * @param type the task type ({@code ffmpeg}, {@code write-file}, or an application's own)
 * @param payload the task's parameters as the server's payload codec encodes them (for {@code
 *     ffmpeg}: {@code arguments}, {@code directories}, {@code mediaDurationMillis})
 */
public record TaskView(String type, Map<String, Object> payload) {

  public TaskView {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(payload, "payload");
  }
}
