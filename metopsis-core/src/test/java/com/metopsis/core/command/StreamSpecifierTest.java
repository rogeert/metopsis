package com.metopsis.core.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class StreamSpecifierTest {

  @Test
  void rendersMapArguments() {
    assertEquals("0", StreamSpecifier.input(0).toMapArgument());
    assertEquals("0:v:0", StreamSpecifier.video(0).fromInput(0).toMapArgument());
    assertEquals("1:a", StreamSpecifier.audio().fromInput(1).toMapArgument());
    assertEquals("0:s?", StreamSpecifier.subtitle().fromInput(0).asOptional().toMapArgument());
    assertEquals("0:V", StreamSpecifier.of(StreamType.VIDEO_NO_ATTACHED_PICTURES).fromInput(0).toMapArgument());
  }

  @Test
  void rendersOptionSuffixesWithoutFileIndex() {
    assertEquals("v", StreamSpecifier.video().toOptionSuffix());
    assertEquals("a:1", StreamSpecifier.audio(1).toOptionSuffix());
    assertEquals("c:v:2", Option.of("-c", StreamSpecifier.video(2), "x").name().substring(1));
  }

  @Test
  void refusesAmbiguousForms() {
    assertThrows(IllegalStateException.class, () -> StreamSpecifier.video().toMapArgument());
    assertThrows(IllegalStateException.class, () -> StreamSpecifier.video().fromInput(0).toOptionSuffix());
    assertThrows(IllegalStateException.class, () -> StreamSpecifier.all().toOptionSuffix());
    assertThrows(IllegalArgumentException.class, () -> StreamSpecifier.video(-1));
  }

  @Test
  void parsesMapForm() {
    assertEquals(StreamSpecifier.video(0).fromInput(0), StreamSpecifier.parse("0:v:0"));
    assertEquals(StreamSpecifier.audio().fromInput(2).asOptional(), StreamSpecifier.parse("2:a?"));
    assertEquals("1:3", StreamSpecifier.parse("1:3").toMapArgument());
    assertThrows(IllegalArgumentException.class, () -> StreamSpecifier.parse("v:0"));
    assertThrows(IllegalArgumentException.class, () -> StreamSpecifier.parse("0:x"));
  }
}
