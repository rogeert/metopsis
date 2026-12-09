package com.metopsis.jobs.spec.codec;

import java.util.LinkedHashMap;
import java.util.Map;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.schema.JsonSchema;

/**
 * Reads JSON documents with SnakeYAML Engine's JSON schema (JSON is a subset of YAML 1.2), so no
 * Jackson major version is pulled in. The counterpart of {@link JsonWriter}.
 */
public final class JsonReader {

  private JsonReader() {}

  /**
   * Reads a JSON object into maps, lists, strings, numbers, booleans and nulls, keeping key order.
   *
   * @throws IllegalArgumentException if the text is not JSON or not an object
   */
  public static Map<String, Object> readObject(String json) {
    Object tree;
    try {
      tree = new Load(LoadSettings.builder().setSchema(new JsonSchema()).build()).loadFromString(json);
    } catch (YamlEngineException e) {
      throw new IllegalArgumentException("Malformed JSON: " + e.getMessage(), e);
    }
    if (!(tree instanceof Map<?, ?> raw)) {
      throw new IllegalArgumentException("JSON document must be an object");
    }
    Map<String, Object> map = new LinkedHashMap<>();
    raw.forEach((k, v) -> map.put(String.valueOf(k), v));
    return map;
  }
}
