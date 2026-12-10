package com.metopsis.engine.task;

import com.metopsis.core.MetopsisException;
import com.metopsis.core.command.LogLevel;
import com.metopsis.core.media.packaging.ContentKeys;
import java.io.IOException;

/** Makes (or checks) a package's content key. Idempotent: an existing key is never replaced. */
public final class WriteKeyTaskHandler implements TaskHandler<WriteKeyTask> {

  public WriteKeyTaskHandler() {
    // stateless
  }

  @Override
  public Class<WriteKeyTask> payloadType() {
    return WriteKeyTask.class;
  }

  @Override
  public void execute(WriteKeyTask task, TaskContext context) {
    try {
      if (task.existing()) {
        ContentKeys.requireExisting(task.encryption());
        context.log(LogLevel.INFO, "Using the package's key " + task.kid());
      } else if (ContentKeys.ensure(task.encryption())) {
        context.log(LogLevel.INFO, "Made content key " + task.kid());
      } else {
        context.log(LogLevel.INFO, "Content key " + task.kid() + " already exists");
      }
    } catch (IOException e) {
      throw new MetopsisException(e.getMessage(), e);
    }
  }
}
