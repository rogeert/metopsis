package com.metopsis.server.api.view;

import java.util.Objects;

/**
 * A title's folder chosen by hand (no library, or "Other folder"): where its package and files
 * would go, and what is there already.
 *
 * @param folder absolute, on the server
 * @param fileName the base name of extracted files
 */
public record FolderRequest(String folder, String fileName) {

  public FolderRequest {
    Objects.requireNonNull(folder, "folder");
    Objects.requireNonNull(fileName, "fileName");
  }
}
