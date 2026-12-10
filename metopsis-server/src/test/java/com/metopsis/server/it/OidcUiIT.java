package com.metopsis.server.it;

import com.metopsis.core.testing.TestMedia;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.server.MetopsisServerApplication;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * The UI under the {@code oidc} profile, over real HTTP: the forward of a client route runs
 * through the security filter chain again (MockMvc does not perform forwards), and Spring
 * Security's own cache headers must not replace the UI's. The issuer is never contacted: no
 * request here carries a token.
 */
class OidcUiIT {

  private static final String ISSUER = "https://issuer.invalid/realms/media";
  private static final HttpClient HTTP = HttpClient.newHttpClient();
  private static ConfigurableApplicationContext server;
  private static URI base;

  @BeforeAll
  static void start() throws IOException {
    TestMedia.binary(); // skips the class without FFmpeg
    Path dir = Files.createDirectories(TestMedia.workDir().resolve("oidc-ui"));
    server = new SpringApplication(MetopsisServerApplication.class)
        .run("--server.port=0", "--spring.profiles.active=oidc", "--METOPSIS_OIDC_ISSUER=" + ISSUER,
            "--metopsis.server.jobs-directory=" + dir, "--metopsis.engine.shutdown-grace=1s");
    base = URI.create("http://localhost:" + server.getEnvironment().getProperty("local.server.port"));
  }

  @AfterAll
  static void stop() {
    if (server != null) {
      server.close();
    }
  }

  private static HttpResponse<String> get(String path) throws IOException, InterruptedException {
    return HTTP.send(HttpRequest.newBuilder(base.resolve(path)).build(), HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void pageAndAssetsArePublicWithTheirCacheHeadersAndTheApiIsNot() throws Exception {
    HttpResponse<String> deepLink = get("/jobs/0b7e6c0e-6d8a-4c1e-9a31-2f5d0c1e9b11");
    assertEquals(200, deepLink.statusCode());
    assertTrue(deepLink.body().contains("<div id=\"root\">"), deepLink.body());
    assertEquals("no-cache", deepLink.headers().firstValue("Cache-Control").orElse(""), deepLink.headers().toString());

    Matcher script = Pattern.compile("src=\"(/assets/[^\"]+\\.js)\"").matcher(deepLink.body());
    assertTrue(script.find(), deepLink.body());
    HttpResponse<String> asset = get(script.group(1));
    assertEquals(200, asset.statusCode());
    assertTrue(asset.headers().firstValue("Cache-Control").orElse("").contains("immutable"), asset.headers().toString());

    HttpResponse<String> config = get("/api/ui-config");
    assertEquals(200, config.statusCode());
    assertTrue(config.body().contains("\"authority\":\"" + ISSUER + "\""), config.body());

    assertEquals(401, get("/api/jobs").statusCode());
    assertEquals(401, get("/api/schema/job-file").statusCode());
  }
}
