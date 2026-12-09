package com.metopsis.server.api.view;

import java.util.List;

/**
 * What the Playback page starts from.
 *
 * @param configured whether links can be made: a token key and a media root are set
 * @param problem why not, when not configured
 * @param baseUrl nginx, as links point to it
 * @param defaultTtlSeconds how long a link works when the request does not say
 * @param maxTtlSeconds the longest a link may work
 * @param truncated whether there were more packages than listed
 */
public record PlaybackView(
    boolean configured,
    @Nullable String problem,
    String baseUrl,
    long defaultTtlSeconds,
    long maxTtlSeconds,
    List<PlaybackPackageView> packages,
    boolean truncated) {

  public PlaybackView {
    packages = List.copyOf(packages);
  }
}
