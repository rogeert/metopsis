package com.metopsis.core.filter;

/**
 * FFmpeg filtergraph escaping (see "Notes on filtergraph escaping" in ffmpeg-filters(1)).
 *
 * <p>There are three levels. The third (shell) never applies here because commands are passed as an
 * argument vector, never through a shell.
 *
 * <ol>
 *   <li><b>Option value</b>: {@code \ ' :} are escaped with a backslash.
 *   <li><b>Filtergraph description</b>: the level-1 result is escaped again for {@code \ ' [ ] , ;}.
 * </ol>
 *
 * Applying level 2 on top of level 1 is what makes the official example {@code
 * drawtext=text=this is a \\\'string\\\'\\: may contain one\, or more\, special characters} come
 * out right; see the unit tests.
 */
final class FilterEscaping {

  private FilterEscaping() {}

  /** Level 1: a single option value. */
  static String escapeValue(String value) {
    return escape(value, "\\':");
  }

  /** Level 2: a whole filter description embedded in a filtergraph. */
  static String escapeForGraph(String filterDescription) {
    return escape(filterDescription, "\\'[],;");
  }

  private static String escape(String text, String specials) {
    StringBuilder sb = new StringBuilder(text.length() + 8);
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (specials.indexOf(c) >= 0) {
        sb.append('\\');
      }
      sb.append(c);
    }
    return sb.toString();
  }
}
