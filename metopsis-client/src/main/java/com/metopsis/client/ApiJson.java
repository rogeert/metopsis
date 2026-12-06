package com.metopsis.client;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** The JSON mapping of the {@code com.metopsis.api} records, as the server writes them. */
public final class ApiJson {

  private static final JsonMapper MAPPER =
      JsonMapper.builder()
          // newer servers may add fields; old clients must keep working
          .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .build();

  private ApiJson() {}

  /** Thread-safe and shared; compact output, dates as ISO-8601 strings. */
  public static JsonMapper mapper() {
    return MAPPER;
  }
}
