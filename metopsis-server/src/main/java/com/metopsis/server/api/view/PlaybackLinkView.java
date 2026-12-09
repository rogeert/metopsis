package com.metopsis.server.api.view;

import java.time.Instant;
import java.util.Objects;

/**
 * A master playlist link: everything under it (variants, segments, the key) works until {@code
 * expiresAt} and from {@code ip} only, when set.
 */
public record PlaybackLinkView(String url, String prefix, String contentId, Instant expiresAt, @Nullable String ip, boolean encrypted) {

  public PlaybackLinkView {
    Objects.requireNonNull(url, "url");
    Objects.requireNonNull(prefix, "prefix");
    Objects.requireNonNull(contentId, "contentId");
    Objects.requireNonNull(expiresAt, "expiresAt");
  }
}
