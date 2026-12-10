package com.metopsis.server.api.view;

import java.util.Objects;

/**
 * Where a title's outputs would go.
 *
 * @param folderTemplate a template for this title only; null: the server's for its kind
 * @param fileTemplate a template for this title only; null: the server's for its kind
 */
public record PlacementRequest(TitleView title, @Nullable String folderTemplate, @Nullable String fileTemplate) {

  public PlacementRequest {
    Objects.requireNonNull(title, "title");
  }
}
