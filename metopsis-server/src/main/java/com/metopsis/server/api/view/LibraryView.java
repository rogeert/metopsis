package com.metopsis.server.api.view;

import java.util.List;
import java.util.Objects;

/**
 * The server's library settings and source roots: what the Sources page starts from.
 *
 * @param root where titles go; null when no library is configured (outputs are then chosen by
 *     hand)
 * @param packageFolder the HLS package's folder inside a title's folder; empty: the title's folder
 * @param templates the defaults; a job may use others
 */
public record LibraryView(
    @Nullable String root, String packageFolder, LayoutTemplatesView templates, List<SourceRootView> sources) {

  public LibraryView {
    Objects.requireNonNull(packageFolder, "packageFolder");
    Objects.requireNonNull(templates, "templates");
    sources = List.copyOf(sources);
  }
}
