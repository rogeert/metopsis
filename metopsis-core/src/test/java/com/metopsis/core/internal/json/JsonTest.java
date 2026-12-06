package com.metopsis.core.internal.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonTest {

  @Test
  void parsesAllValueTypes() {
    Object parsed =
        Json.parse(
            " {\"s\":\"a\\\"b\\u00e8\\n\",\"n\":-12.5e2,\"i\":7,\"t\":true,\"f\":false,\"z\":null,"
                + "\"arr\":[1,[],{}],\"obj\":{\"k\":\"v\"}} ");
    Map<?, ?> map = (Map<?, ?>) parsed;
    assertEquals("a\"bè\n", map.get("s"));
    assertEquals(new BigDecimal("-12.5e2"), map.get("n"));
    assertEquals(Boolean.TRUE, map.get("t"));
    assertEquals(Boolean.FALSE, map.get("f"));
    assertTrue(map.containsKey("z") && map.get("z") == null);
    assertEquals(List.of(new BigDecimal(1), List.of(), Map.of()), map.get("arr"));
  }

  @Test
  void typedViewIsLenientAboutFfprobeConventions() {
    JsonObject o =
        Json.parseObject("{\"duration\":\"12.500000\",\"width\":640,\"bit_rate\":\"N/A\",\"tags\":{\"language\":\"ita\"},"
            + "\"disposition\":{\"default\":1,\"forced\":0}}");
    assertEquals(12.5, o.doubleValue("duration").getAsDouble(), 1e-9);
    assertEquals(640, o.intValue("width").getAsInt());
    assertTrue(o.longValue("bit_rate").isEmpty());
    assertTrue(o.string("missing").isEmpty());
    assertEquals(Map.of("language", "ita"), o.object("tags").orElseThrow().asStringMap());
    assertEquals(List.of("default"), o.object("disposition").orElseThrow().truthyKeys());
  }

  @Test
  void rejectsMalformedInput() {
    assertThrows(JsonException.class, () -> Json.parse("{\"a\":1,}"));
    assertThrows(JsonException.class, () -> Json.parse("[1 2]"));
    assertThrows(JsonException.class, () -> Json.parse("\"unterminated"));
    assertThrows(JsonException.class, () -> Json.parse("{} trailing"));
    assertThrows(JsonException.class, () -> Json.parse("[".repeat(100)));
    assertThrows(JsonException.class, () -> Json.parseObject("[]"));
  }
}
