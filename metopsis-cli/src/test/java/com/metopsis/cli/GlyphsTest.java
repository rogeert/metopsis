package com.metopsis.cli;

import static org.junit.jupiter.api.Assertions.assertSame;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class GlyphsTest {

  @Test
  void unicodeWhenTheCharsetCanEncodeEverySymbol() {
    assertSame(Glyphs.UNICODE, Glyphs.forCharset(StandardCharsets.UTF_8));
    assertSame(Glyphs.UNICODE, Glyphs.forCharset(StandardCharsets.UTF_16LE));
  }

  @Test
  void asciiForLegacyCodePages() {
    // Typical Windows console / pipe encodings: some symbols encodable (… in 1252, █ in 437), not all.
    assertSame(Glyphs.ASCII, Glyphs.forCharset(Charset.forName("windows-1252")));
    assertSame(Glyphs.ASCII, Glyphs.forCharset(Charset.forName("IBM437")));
    assertSame(Glyphs.ASCII, Glyphs.forCharset(Charset.forName("IBM850")));
    assertSame(Glyphs.ASCII, Glyphs.forCharset(StandardCharsets.US_ASCII));
  }
}
