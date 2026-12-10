package com.metopsis.engine.task;

import com.metopsis.core.MetopsisException;
import com.metopsis.core.command.LogLevel;
import com.metopsis.core.media.packaging.SegmentEncryptor;
import com.metopsis.engine.JobProgress;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Encrypts one rendition folder at a time, checking for a stop between them. Idempotent: a
 * rendition is re-encrypted from its clear copy, to the same bytes, until it is published.
 */
public final class EncryptSegmentsTaskHandler implements TaskHandler<EncryptSegmentsTask> {

  public EncryptSegmentsTaskHandler() {
    // stateless
  }

  @Override
  public Class<EncryptSegmentsTask> payloadType() {
    return EncryptSegmentsTask.class;
  }

  @Override
  public void execute(EncryptSegmentsTask task, TaskContext context) throws InterruptedException {
    int done = 0;
    for (Path dir : task.directories()) {
      if (Thread.interrupted()) {
        throw new InterruptedException();
      }
      try {
        SegmentEncryptor.encrypt(task.encryption(), List.of(dir));
      } catch (IOException e) {
        throw new MetopsisException(e.getMessage(), e);
      }
      done++;
      context.log(LogLevel.INFO, "Encrypted " + dir.getParent().getFileName() + "/" + dir.getFileName());
      context.reportProgress(JobProgress.of(100.0 * done / task.directories().size(), null));
    }
  }
}
