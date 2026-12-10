package com.metopsis.engine.task;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Write the {@code master.m3u8} of a package an {@code hls} job made: like {@link WriteFileTask},
 * but under the master's lock, so a track job merging into the same package at that moment is not
 * lost (see {@code MasterPlaylistFiles}).
 */
public record WriteMasterTask(Path master, String content) implements TaskPayload {

  public static final String TYPE = "write-master";

  public WriteMasterTask {
    Objects.requireNonNull(master);
    Objects.requireNonNull(content);
  }

  @Override
  public String type() {
    return TYPE;
  }
}
