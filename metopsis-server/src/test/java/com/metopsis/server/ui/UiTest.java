package com.metopsis.server.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.metopsis.server.api.view.UiConfigView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** The UI's routes, config and schema without authentication; see OidcSecurityTest for oidc. */
@SpringBootTest(properties = "metopsis.engine.shutdown-grace=200ms")
@AutoConfigureMockMvc
@EnabledIf("com.metopsis.server.TestSupport#ffmpegAvailable")
class UiTest {

  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;

  private MockHttpServletResponse call(String path) throws Exception {
    return mvc.perform(get(path)).andReturn().getResponse();
  }

  @Test
  void clientRoutesForwardToThePage() throws Exception {
    for (String path : new String[] {"/", "/jobs", "/jobs/0b7e6c0e-6d8a-4c1e-9a31-2f5d0c1e9b11", "/submit", "/sources", "/pools", "/callback"}) {
      MockHttpServletResponse response = call(path);
      assertEquals(200, response.getStatus(), path);
      assertEquals("/index.html", response.getForwardedUrl(), path);
    }
    assertEquals(404, call("/jobs/a/b").getStatus(), "only the declared routes");
  }

  @Test
  void withoutOidcTheConfigSaysSo() throws Exception {
    MockHttpServletResponse response = call("/api/ui-config");
    assertEquals(200, response.getStatus());
    assertEquals("{\"oidc\":null}", response.getContentAsString(), "the field is present, as the contract says");
    assertEquals(new UiConfigView(null), json.readValue(response.getContentAsString(), UiConfigView.class));
  }

  @Test
  void servesTheJobFileSchema() throws Exception {
    MockHttpServletResponse response = call("/api/schema/job-file");
    assertEquals(200, response.getStatus());
    assertTrue(response.getContentType().startsWith(UiController.SCHEMA_JSON), response.getContentType());
    assertTrue(response.getContentAsString().contains("\"const\": \"metopsis/v1\""), "the bundled schema");
  }
}
