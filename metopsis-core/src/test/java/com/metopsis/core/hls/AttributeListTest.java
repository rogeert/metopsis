package com.metopsis.core.hls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AttributeListTest {

  private static final Set<String> ALLOWED = Set.of("BANDWIDTH", "CODECS", "RESOLUTION", "DEFAULT", "FRAME-RATE", "NAME");

  private static AttributeList parse(String text) {
    return AttributeList.parse(text, 7, ALLOWED);
  }

  @Test
  void quotedStringsMayHoldCommas() {
    AttributeList list = parse("BANDWIDTH=800000,CODECS=\"avc1.64001F, mp4a.40.2\",RESOLUTION=1280x720");

    assertEquals(800_000L, list.requiredLong("BANDWIDTH"));
    assertEquals(List.of("avc1.64001F", "mp4a.40.2"), list.list("CODECS"));
    assertEquals(Optional.of(new VariantStream.Resolution(1280, 720)), list.resolution("RESOLUTION"));
  }

  @Test
  void typedGettersReportAbsenceAndDefaults() {
    AttributeList list = parse("NAME=\"Italian\"");

    assertTrue(list.has("NAME"));
    assertFalse(list.has("DEFAULT"));
    assertTrue(list.yesNo("DEFAULT", true));
    assertEquals(OptionalInt.empty(), list.integer("BANDWIDTH"));
    assertTrue(list.decimal("FRAME-RATE").isEmpty());
    assertEquals(List.of(), list.list("CODECS"));
  }

  @Test
  void badValuesNameTheAttributeAndTheLine() {
    PlaylistParseException e = assertThrows(PlaylistParseException.class, () -> parse("BANDWIDTH=fast").requiredLong("BANDWIDTH"));
    assertTrue(e.getMessage().contains("7"), e.getMessage());
    assertTrue(e.getMessage().contains("BANDWIDTH must be a whole number, found 'fast'"), e.getMessage());

    assertThrows(PlaylistParseException.class, () -> parse("DEFAULT=MAYBE").yesNo("DEFAULT", false));
    assertThrows(PlaylistParseException.class, () -> parse("RESOLUTION=1280").resolution("RESOLUTION"));
    assertThrows(PlaylistParseException.class, () -> parse("NAME=\"x\"").required("BANDWIDTH"));
  }

  @Test
  void refusesWhatCannotBeRewritten() {
    assertThrows(PlaylistParseException.class, () -> parse("HDCP-LEVEL=TYPE-0"), "an unknown attribute would be lost");
    assertThrows(PlaylistParseException.class, () -> parse("BANDWIDTH=1,BANDWIDTH=2"));
    assertThrows(PlaylistParseException.class, () -> parse("NAME=\"open"));
    assertThrows(PlaylistParseException.class, () -> parse("NAME=\"a\"x"));
    assertThrows(PlaylistParseException.class, () -> parse("BANDWIDTH"));
  }

  @Test
  void builderWritesInOrderAndRefusesUnquotableValues() {
    String rendered =
        new AttributeList.Builder()
            .plain("BANDWIDTH", 800_000)
            .quoted("CODECS", "avc1.64001F,mp4a.40.2")
            .quoted("NAME", Optional.empty())
            .yesNo("DEFAULT", true)
            .decimal("FRAME-RATE", 29.97002997, 3)
            .toString();

    assertEquals("BANDWIDTH=800000,CODECS=\"avc1.64001F,mp4a.40.2\",DEFAULT=YES,FRAME-RATE=29.970", rendered);
    assertThrows(IllegalArgumentException.class, () -> new AttributeList.Builder().quoted("NAME", "say \"hi\""));
  }
}
