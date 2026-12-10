package com.metopsis.server.api.view;

import java.util.List;
import java.util.Objects;

/**
 * Where a title's outputs go, and what is already there.
 *
 * @param folder the title's folder, absolute
 * @param relativeFolder the same under the library root, with {@code /}; empty for a folder chosen
 *     by hand
 * @param packageFolder the HLS package's folder, absolute: an {@code hls} task's {@code output}
 * @param fileName the base name of extracted files ({@code Severance - S01E03}); a language and an
 *     extension are added to it
 * @param packageExists a {@code master.m3u8} is already there: tracks can be added to it
 * @param tracks the package's audio and subtitle folders ({@code audio/it}, {@code sub/en}); empty
 *     when there is no package, or its master cannot be read
 * @param files files already in the title's folder named after it ({@code Severance - S01E03.it.srt}),
 *     so new ones are named apart instead of overwriting them
 */
public record PlacementView(
    String folder,
    String relativeFolder,
    String packageFolder,
    String fileName,
    boolean packageExists,
    List<String> tracks,
    List<String> files) {

  public PlacementView {
    Objects.requireNonNull(folder, "folder");
    Objects.requireNonNull(relativeFolder, "relativeFolder");
    Objects.requireNonNull(packageFolder, "packageFolder");
    Objects.requireNonNull(fileName, "fileName");
    tracks = List.copyOf(tracks);
    files = List.copyOf(files);
  }
}
