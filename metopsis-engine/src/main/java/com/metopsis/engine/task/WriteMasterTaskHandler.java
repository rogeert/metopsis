package com.metopsis.engine.task;

import com.metopsis.core.media.packaging.MasterPlaylistFiles;

/** Writes the master under its lock, atomically. Idempotent: a retry writes the same text. */
public final class WriteMasterTaskHandler implements TaskHandler<WriteMasterTask> {

  public WriteMasterTaskHandler() {
    // stateless
  }

  @Override
  public Class<WriteMasterTask> payloadType() {
    return WriteMasterTask.class;
  }

  @Override
  public void execute(WriteMasterTask task, TaskContext context) {
    MasterPlaylistFiles.replace("master", task.master(), task.content());
  }
}
