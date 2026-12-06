package com.metopsis.cli;

import com.metopsis.client.ApiJson;
import java.io.PrintStream;
import org.snakeyaml.engine.v2.api.Dump;
import org.snakeyaml.engine.v2.api.DumpSettings;
import org.snakeyaml.engine.v2.common.FlowStyle;
import tools.jackson.databind.SerializationFeature;

/** {@code -o}: tables for people; JSON or YAML for scripts, with the API's records unchanged. */
enum OutputFormat {
  TABLE,
  JSON,
  YAML;

  /** Prints an API record (or a list of them) as JSON or YAML. */
  void print(Object value, PrintStream out) {
    switch (this) {
      case JSON -> out.println(ApiJson.mapper().writer().with(SerializationFeature.INDENT_OUTPUT).writeValueAsString(value));
      // through Jackson first, so YAML has the same field names and ISO dates as JSON
      case YAML ->
          out.print(new Dump(DumpSettings.builder().setDefaultFlowStyle(FlowStyle.BLOCK).build())
              .dumpToString(ApiJson.mapper().convertValue(value, Object.class)));
      case TABLE -> throw new IllegalStateException("tables are printed by each command");
    }
  }
}
