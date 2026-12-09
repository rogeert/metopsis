package com.metopsis.server.api.view;

import java.util.Objects;

/**
 * A link to a package's master playlist.
 *
 * @param path the master playlist, relative to the media root ({@link PlaybackPackageView#path()})
 * @param contentId 1-64 letters, digits, {@code -} or {@code _}; null: the package's default
 * @param ttlSeconds how long the link works; null: the server's default
 * @param ip the only client address the link works from, as nginx sees it; null: any
 */
public record PlaybackLinkRequest(String path, @Nullable String contentId, @Nullable Long ttlSeconds, @Nullable String ip) {

  public PlaybackLinkRequest {
    Objects.requireNonNull(path, "path");
  }
}
