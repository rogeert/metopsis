package com.metopsis.core.hls;

/** A playlist that cannot be read, with the line at fault ({@code 0} when it is the whole file). */
public final class PlaylistParseException extends IllegalArgumentException {

  private final int line;

  public PlaylistParseException(int line, String message) {
    super(line > 0 ? "line " + line + ": " + message : message);
    this.line = line;
  }

  /** 1-based; 0 when the problem is not on one line. */
  public int line() {
    return line;
  }
}
