package com.metopsis.core.hls;

import java.util.ArrayList;
import java.util.List;

/** A playlist's lines, stripped, with their 1-based numbers; any line ending is accepted. */
record PlaylistLines(List<Line> lines) {

  record Line(int number, String text) {

    boolean isBlank() {
      return text.isEmpty();
    }

    boolean isTag() {
      return text.startsWith("#EXT");
    }

    boolean isComment() {
      return text.startsWith("#") && !isTag();
    }

    /** The tag name, e.g. {@code #EXT-X-MEDIA}. */
    String tag() {
      int colon = text.indexOf(':');
      return colon < 0 ? text : text.substring(0, colon);
    }

    /** What follows the tag's colon; empty for a tag without value. */
    String value() {
      int colon = text.indexOf(':');
      return colon < 0 ? "" : text.substring(colon + 1);
    }
  }

  PlaylistLines {
    lines = List.copyOf(lines);
  }

  static PlaylistLines of(String text) {
    String[] raw = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
    List<Line> lines = new ArrayList<>(raw.length);
    for (int i = 0; i < raw.length; i++) {
      lines.add(new Line(i + 1, raw[i].strip()));
    }
    return new PlaylistLines(lines);
  }

  /** The lines after the {@code #EXTM3U} header, which must be the first non-blank line. */
  List<Line> afterHeader() {
    int first = 0;
    while (first < lines.size() && lines.get(first).isBlank()) {
      first++;
    }
    if (first == lines.size() || !lines.get(first).text().equals("#EXTM3U")) {
      throw new PlaylistParseException(first + 1, "not a playlist: the first line must be #EXTM3U");
    }
    return lines.subList(first + 1, lines.size());
  }
}
