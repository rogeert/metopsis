package com.metopsis.server.library;

import com.metopsis.core.MetopsisException;
import java.util.Locale;

/** A title that cannot be placed, with the request field at fault so the UI can show it there. */
public final class PlacementException extends MetopsisException {

  /** The part of the request at fault. */
  public enum Field {
    /** No library root is configured. */
    LIBRARY,
    TITLE,
    FOLDER_TEMPLATE,
    FILE_TEMPLATE,
    /** A folder chosen by hand. */
    FOLDER,
    FILE_NAME;

    /** As the request names it: {@code folderTemplate}. */
    public String jsonName() {
      String[] words = name().toLowerCase(Locale.ROOT).split("_");
      return words.length == 1 ? words[0] : words[0] + Character.toUpperCase(words[1].charAt(0)) + words[1].substring(1);
    }
  }

  private final Field field;
  private final int position;

  /** @param position 0-based character of a template, or -1 */
  public PlacementException(Field field, int position, String message) {
    super(message);
    this.field = field;
    this.position = position;
  }

  public Field field() {
    return field;
  }

  public int position() {
    return position;
  }
}
