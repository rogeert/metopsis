package com.metopsis.server.ui;

import com.metopsis.server.api.view.UiConfigView;
import com.metopsis.server.api.view.UiOidcView;
import com.metopsis.engine.jobfile.JobFile;
import com.metopsis.server.MetopsisServerProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The two documents the UI loads besides the job API. */
@RestController
public class UiController {

  static final String SCHEMA_JSON = "application/schema+json";

  private final UiConfigView config;
  private final String jobFileSchema = JobFile.jsonSchema();

  public UiController(MetopsisServerProperties properties) {
    MetopsisServerProperties.Ui.Oidc oidc = properties.ui().oidc();
    this.config = new UiConfigView(oidc == null ? null : new UiOidcView(oidc.authority(), oidc.clientId(), oidc.scope()));
  }

  /** Public even under the {@code oidc} profile: the UI reads it to know where to log in. */
  @GetMapping("/api/ui-config")
  public UiConfigView uiConfig() {
    return config;
  }

  /** The JSON Schema of job files, for the submit page's YAML editor. */
  @GetMapping(path = "/api/schema/job-file", produces = SCHEMA_JSON)
  public String jobFileSchema() {
    return jobFileSchema;
  }
}
