package com.metopsis.engine.jobfile;

import com.metopsis.engine.jobfile.JobFile.TaskDefinition;
import com.metopsis.engine.jobfile.internal.YamlNode;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Reads the {@code task:} of one type (strategy). A reader limits the mapping to its own keys and
 * reports every problem with them to the node's problems, so a file is checked in one pass.
 */
interface TaskReader {

  /**
   * @param task the task mapping; its {@code type} is this reader's
   * @return empty when a problem was reported
   */
  Optional<TaskDefinition> read(YamlNode task, FilePaths paths);

  /** Paths as written in a job file: relative to the file's directory, {@code ~/} for the home. */
  record FilePaths(Path baseDirectory) {

    Path resolve(String text) {
      String expanded = text.startsWith("~/") ? System.getProperty("user.home") + text.substring(1) : text;
      return baseDirectory.resolve(expanded).normalize();
    }
  }
}
