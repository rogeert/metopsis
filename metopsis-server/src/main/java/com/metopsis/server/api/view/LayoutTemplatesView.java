package com.metopsis.server.api.view;

import java.util.Objects;

/**
 * Layout templates, two per kind: the title's folder (under the library root) and the base name of
 * files extracted from it. Fields: {@code {title}}, {@code {year}} (movies); {@code {show}},
 * {@code {year}}, {@code {season}}, {@code {episode}}, {@code {title}} (episodes); {@code
 * {season:00}} pads; {@code [...]} is left out when a field in it is unknown.
 */
public record LayoutTemplatesView(String movieFolder, String movieFile, String episodeFolder, String episodeFile) {

  public LayoutTemplatesView {
    Objects.requireNonNull(movieFolder, "movieFolder");
    Objects.requireNonNull(movieFile, "movieFile");
    Objects.requireNonNull(episodeFolder, "episodeFolder");
    Objects.requireNonNull(episodeFile, "episodeFile");
  }
}
