package com.metopsis.engine.task;

import com.metopsis.core.hls.MasterUpdate;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Add audio or subtitle renditions to the {@code master.m3u8} of an existing HLS package: the last
 * step of a job that adds a language to a package.
 */
public record UpdateMasterTask(Path master, List<MasterUpdate> updates) implements TaskPayload {

  public static final String TYPE = "update-master";

  public UpdateMasterTask {
    Objects.requireNonNull(master);
    updates = List.copyOf(updates);
  }

  @Override
  public String type() {
    return TYPE;
  }
}
