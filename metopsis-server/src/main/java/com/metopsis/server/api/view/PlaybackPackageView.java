package com.metopsis.server.api.view;

import java.time.Instant;
import java.util.Objects;

/**
 * An HLS package nginx can serve.
 *
 * @param path its master playlist, relative to the media root, with {@code /} separators: what a
 *     link is asked for
 * @param title the title's folder, for display
 * @param prefix the first URL segment: {@code movie}, {@code episode} or the configured default
 * @param contentId the id links use when the request gives none: stable for the path
 * @param encrypted whether the master announces a content key (AES-128)
 */
public record PlaybackPackageView(String path, String title, String prefix, String contentId, boolean encrypted, Instant modified) {

  public PlaybackPackageView {
    Objects.requireNonNull(path, "path");
    Objects.requireNonNull(title, "title");
    Objects.requireNonNull(prefix, "prefix");
    Objects.requireNonNull(contentId, "contentId");
    Objects.requireNonNull(modified, "modified");
  }
}
