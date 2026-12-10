package com.metopsis.engine.task;

import java.nio.file.Path;
import java.util.Objects;

/** Write a small text file (a playlist, a manifest) atomically. */
public record WriteFileTask(Path path, String content) implements TaskPayload {

  public static final String TYPE = "write-file";

  public WriteFileTask {
    Objects.requireNonNull(path);
    Objects.requireNonNull(content);
  }

  @Override
  public String type() {
    return TYPE;
  }
}
