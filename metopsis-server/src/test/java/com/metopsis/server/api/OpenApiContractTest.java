package com.metopsis.server.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Produces {@code target/openapi/openapi.json} and checks the parts clients rely on. Done as a test
 * (MockMvc, no port) so the build needs no running server.
 *
 * <p>The UI generates its types from a committed copy, {@code src/main/ui/src/api/openapi.json}
 * (the UI is built before the server). This test fails when that copy is out of date; refresh it
 * with {@code mvn -pl metopsis-server -am verify -Dmetopsis.openapi.update=true}, then rebuild.
 */
@SpringBootTest(properties = "metopsis.engine.shutdown-grace=200ms")
@AutoConfigureMockMvc
@EnabledIf("com.metopsis.server.TestSupport#ffmpegAvailable")
class OpenApiContractTest {

  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;

  @Test
  void writesAndChecksTheOpenApiDocument() throws Exception {
    MockHttpServletResponse response = mvc.perform(get("/v3/api-docs")).andReturn().getResponse();
    assertEquals(200, response.getStatus());
    String document = response.getContentAsString(StandardCharsets.UTF_8);
    Path out = Path.of("target", "openapi", "openapi.json");
    Files.createDirectories(out.getParent());
    Files.writeString(out, document);
    Map<String, Object> generated = json.readValue(document, new TypeReference<>() {});
    Path committed = Path.of("src", "main", "ui", "src", "api", "openapi.json");
    if (Boolean.getBoolean("metopsis.openapi.update")) {
      // pretty and LF-only, so the committed file diffs well on every OS
      Files.writeString(committed, json.writer().withDefaultPrettyPrinter().writeValueAsString(generated).replace("\r\n", "\n") + "\n");
    }
    assertEquals(generated, json.readValue(Files.readString(committed), new TypeReference<Map<String, Object>>() {}),
        "src/main/ui/src/api/openapi.json is out of date: run mvn -pl metopsis-server -am verify -Dmetopsis.openapi.update=true");

    Map<String, Object> api = json.readValue(document, new TypeReference<>() {});
    Map<?, ?> paths = (Map<?, ?>) api.get("paths");
    for (String path : List.of("/api/jobs", "/api/jobs/{id}", "/api/jobs:validate", "/api/jobs/{id}/cancel",
        "/api/jobs/{id}/retry", "/api/jobs/{id}/log", "/api/groups/{group}/cancel", "/api/pools", "/api/events",
        "/api/library", "/api/library:place", "/api/sources/{root}/entries", "/api/sources/{root}/probe", "/api/sources:probe",
        "/api/playback", "/api/playback/links", "/api/playback/checks")) {
      assertTrue(paths.containsKey(path), () -> "missing " + path + " in " + paths.keySet());
    }
    Map<?, ?> schemas = (Map<?, ?>) ((Map<?, ?>) api.get("components")).get("schemas");
    for (String schema : List.of("JobView", "JobEventView", "SubmissionView", "ValidationView", "LogLineView", "PoolView",
        "LibraryView", "PlacementView", "SourceListingView", "SourceView", "StreamView", "TitleView",
        "PlaybackView", "PlaybackPackageView", "PlaybackLinkView", "PlaybackCheckView")) {
      assertTrue(schemas.containsKey(schema), () -> "missing schema " + schema + " in " + schemas.keySet());
    }
    Map<?, ?> job = (Map<?, ?>) schemas.get("JobView");
    assertEquals(java.util.Arrays.stream(com.metopsis.server.api.view.JobView.class.getRecordComponents()).map(c -> c.getName()).sorted().toList(),
        ((List<?>) job.get("required")).stream().sorted().toList(), "every component is required");
    assertEquals(List.of(Map.of("$ref", "#/components/schemas/ProgressView"), Map.of("type", "null")),
        ((Map<?, ?>) ((Map<?, ?>) job.get("properties")).get("progress")).get("oneOf"), "a nullable reference");
    assertEquals(List.of("string", "null"), ((Map<?, ?>) ((Map<?, ?>) job.get("properties")).get("group")).get("type"), "nullable ones say so");
    Map<?, ?> submit = (Map<?, ?>) ((Map<?, ?>) paths.get("/api/jobs")).get("post");
    Map<?, ?> content = (Map<?, ?>) ((Map<?, ?>) submit.get("requestBody")).get("content");
    assertTrue(content.containsKey("application/yaml"), content.keySet().toString());
  }
}
