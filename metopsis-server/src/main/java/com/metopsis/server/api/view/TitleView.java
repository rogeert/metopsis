package com.metopsis.server.api.view;

import java.util.Objects;

/**
 * What a source is in the library. A movie has a {@code title} and maybe a {@code year}; an episode
 * has a {@code show}, {@code season}, {@code episode}, maybe a {@code year} (the show's) and a
 * {@code title} (the episode's). Fields of the other kind are null.
 *
 * @param season 0 for specials
 */
public record TitleView(
    TitleKind kind,
    @Nullable String title,
    @Nullable Integer year,
    @Nullable String show,
    @Nullable Integer season,
    @Nullable Integer episode) {

  public TitleView {
    Objects.requireNonNull(kind, "kind");
  }
}
