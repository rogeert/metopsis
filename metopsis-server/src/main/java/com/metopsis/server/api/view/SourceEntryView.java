package com.metopsis.server.api.view;

import java.time.Instant;
import java.util.Objects;

/**
 * A folder or file in a source root.
 *
 * @param path relative to the root, with {@code /} separators: what the other source calls take
 * @param size bytes; 0 for folders
 */
public record SourceEntryView(String name, String path, SourceEntryKind kind, long size, Instant modified) {

  public SourceEntryView {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(path, "path");
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(modified, "modified");
  }
}
