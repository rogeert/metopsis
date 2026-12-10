package com.metopsis.server.api.view;

import java.util.List;
import java.util.Objects;

/**
 * A folder of a source root: folders first, then files, by name.
 *
 * @param path the folder, relative to the root ({@code ""} for the root)
 * @param truncated the folder has more entries than were listed
 */
public record SourceListingView(String root, String path, List<SourceEntryView> entries, boolean truncated) {

  public SourceListingView {
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(path, "path");
    entries = List.copyOf(entries);
  }
}
