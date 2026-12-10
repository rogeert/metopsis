package com.metopsis.engine.jobfile;

import java.util.Objects;

/**
 * One thing wrong with a job file.
 *
 * @param path where, e.g. {@code jobs[2].task.ladder[0]}; empty for the document itself
 */
public record Problem(String path, String message) {

  public Problem {
    Objects.requireNonNull(path);
    Objects.requireNonNull(message);
  }

  @Override
  public String toString() {
    return path.isEmpty() ? message : path + ": " + message;
  }
}
