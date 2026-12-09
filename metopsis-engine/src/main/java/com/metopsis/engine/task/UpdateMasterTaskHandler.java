package com.metopsis.engine.task;

import com.metopsis.core.media.packaging.MasterPlaylistFiles;

/**
 * Merges the renditions into the master under its lock (see {@link MasterPlaylistFiles}).
 * Idempotent: a rendition replaces the one at the same URI, so a retry leaves one entry.
 */
public final class UpdateMasterTaskHandler implements TaskHandler<UpdateMasterTask> {

  public UpdateMasterTaskHandler() {
    // stateless
  }

  @Override
  public Class<UpdateMasterTask> payloadType() {
    return UpdateMasterTask.class;
  }

  @Override
  public void execute(UpdateMasterTask task, TaskContext context) {
    MasterPlaylistFiles.update("master", task.master(), task.updates());
  }
}
