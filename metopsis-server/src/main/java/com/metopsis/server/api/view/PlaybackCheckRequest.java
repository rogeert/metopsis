package com.metopsis.server.api.view;

import java.util.Objects;

/** Checks nginx's protection of one package ({@link PlaybackPackageView#path()}). */
public record PlaybackCheckRequest(String path) {

  public PlaybackCheckRequest {
    Objects.requireNonNull(path, "path");
  }
}
