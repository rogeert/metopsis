package com.metopsis.server.api.view;

import java.util.List;
import java.util.Objects;

/**
 * A probed source file.
 *
 * @param path relative to the root
 * @param file the absolute path on the server: what a job file's {@code input} takes
 * @param durationMillis null when the container does not say
 * @param title what the file probably is, guessed from its name and folders; null when the name
 *     says too little
 */
public record SourceView(
    String root,
    String path,
    String file,
    String container,
    @Nullable Long durationMillis,
    @Nullable Long sizeBytes,
    @Nullable Long bitRate,
    List<StreamView> streams,
    @Nullable TitleView title) {

  public SourceView {
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(path, "path");
    Objects.requireNonNull(file, "file");
    Objects.requireNonNull(container, "container");
    streams = List.copyOf(streams);
  }
}
