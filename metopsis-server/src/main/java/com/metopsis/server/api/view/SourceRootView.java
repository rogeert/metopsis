package com.metopsis.server.api.view;

import java.util.Objects;

/**
 * A folder sources are picked from, as configured on the server ({@code metopsis.server.sources}).
 *
 * @param name what paths are relative to in the other source calls
 * @param path where it is on the server, for display
 */
public record SourceRootView(String name, String path) {

  public SourceRootView {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(path, "path");
  }
}
