package com.metopsis.engine.task;

import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Writes to a temporary sibling, then renames: readers never see a partial file. */
public final class WriteFileTaskHandler implements TaskHandler<WriteFileTask> {

  public WriteFileTaskHandler() {
    // stateless
  }

  @Override
  public Class<WriteFileTask> payloadType() {
    return WriteFileTask.class;
  }

  @Override
  public void execute(WriteFileTask task, TaskContext context) throws Exception {
    Path target = task.path().toAbsolutePath();
    Files.createDirectories(target.getParent());
    Path temp = Files.createTempFile(target.getParent(), "." + target.getFileName(), ".tmp");
    try {
      Files.writeString(temp, task.content(), StandardCharsets.UTF_8);
      try {
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(temp);
    }
  }
}
