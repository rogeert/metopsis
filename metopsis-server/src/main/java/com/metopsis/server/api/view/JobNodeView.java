package com.metopsis.server.api.view;

import java.util.List;
import java.util.Objects;

/**
 * A job that a job file would create.
 *
 * @param key unique within the file, e.g. {@code movie/video-720p}
 * @param dependsOn keys of the jobs it waits for
 */
public record JobNodeView(String key, String name, String pool, List<String> dependsOn) {

  public JobNodeView {
    Objects.requireNonNull(key, "key");
    dependsOn = List.copyOf(dependsOn);
  }
}
