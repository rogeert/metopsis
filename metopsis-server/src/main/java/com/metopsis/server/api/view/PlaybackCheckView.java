package com.metopsis.server.api.view;

import java.util.Objects;

/**
 * One request the server made to nginx, and whether nginx answered as it should.
 *
 * @param expected what a protected server answers, e.g. {@code 403}
 * @param actual what nginx answered; {@code error} when it could not be reached
 * @param detail why it failed, or what was seen
 */
public record PlaybackCheckView(String name, String expected, String actual, boolean passed, @Nullable String detail) {

  public PlaybackCheckView {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(expected, "expected");
    Objects.requireNonNull(actual, "actual");
  }
}
