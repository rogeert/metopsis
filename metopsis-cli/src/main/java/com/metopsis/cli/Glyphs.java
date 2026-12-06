package com.metopsis.cli;

import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.util.stream.Stream;

/**
 * The symbols the CLI prints, chosen per output stream.
 *
 * <p>Windows consoles often run a legacy code page (437, 850, 1252), and Java encodes {@code
 * System.out} with it ({@code stdout.encoding}); unencodable characters come out as {@code ?}.
 * When the stream's charset cannot encode every Unicode symbol, the whole ASCII set is used
 * instead, so the output never mixes the two.
 */
record Glyphs(
    String started,
    String succeeded,
    String retrying,
    String failed,
    String cancelled,
    String skipped,
    String arrow,
    String ellipsis,
    String barFull,
    String barEmpty) {

  static final Glyphs UNICODE = new Glyphs("▶", "✓", "↻", "✗", "■", "–", "→", "…", "█", "░");
  static final Glyphs ASCII = new Glyphs(">", "OK", "~", "FAIL", "X", "-", "->", "...", "#", ".");

  static Glyphs forStream(PrintStream stream) {
    return forCharset(stream.charset());
  }

  static Glyphs forCharset(Charset charset) {
    if (!charset.canEncode()) {
      return ASCII;
    }
    CharsetEncoder encoder = charset.newEncoder();
    boolean all =
        Stream.of(UNICODE.started, UNICODE.succeeded, UNICODE.retrying, UNICODE.failed, UNICODE.cancelled,
                UNICODE.skipped, UNICODE.arrow, UNICODE.ellipsis, UNICODE.barFull, UNICODE.barEmpty)
            .allMatch(encoder::canEncode);
    return all ? UNICODE : ASCII;
  }
}
