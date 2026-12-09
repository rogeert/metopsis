package com.metopsis.server.api.view;

import java.util.Objects;

/**
 * One problem in a job file. Error responses (RFC 9457 problem details) list them under {@code
 * problems}.
 *
 * @param path where in the file, e.g. {@code jobs[movie].task.input}
 */
public record ProblemView(String path, String message) {

  public ProblemView {
    Objects.requireNonNull(path, "path");
    Objects.requireNonNull(message, "message");
  }
}
