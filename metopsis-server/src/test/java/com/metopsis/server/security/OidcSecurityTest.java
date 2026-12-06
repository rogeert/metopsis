package com.metopsis.server.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.metopsis.server.TestSupport;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The {@code oidc} profile end to end through the filter chain: tokens are decoded by a stub
 * decoder ({@code viewer-token}, {@code operator-token}) into JWTs carrying Keycloak-style {@code
 * realm_access.roles}, so the real roles converter runs.
 */
@SpringBootTest(properties = {
  "metopsis.engine.shutdown-grace=200ms",
  "spring.security.oauth2.resourceserver.jwt.issuer-uri=https://issuer.invalid/realms/test"
})
@AutoConfigureMockMvc
@ActiveProfiles("oidc")
@EnabledIf("com.metopsis.server.TestSupport#ffmpegAvailable")
class OidcSecurityTest {

  @TestConfiguration
  static class Tokens {
    @Bean
    JwtDecoder jwtDecoder() {
      return token -> switch (token) {
        case "viewer-token", "operator-token", "nobody-token" ->
            Jwt.withTokenValue(token)
                .header("alg", "none")
                .subject("user")
                .claim("preferred_username", token.replace("-token", ""))
                .claim("realm_access", Map.of("roles", token.startsWith("nobody") ? List.of() : List.of(token.replace("-token", ""))))
                .build();
        default -> throw new BadJwtException("bad token");
      };
    }
  }

  @Autowired MockMvc mvc;

  private int status(RequestBuilder request) throws Exception {
    return mvc.perform(request).andReturn().getResponse().getStatus();
  }

  private static MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
    return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
  }

  private static MockHttpServletRequestBuilder validate() {
    return post("/api/jobs:validate").contentType(MediaType.parseMediaType("application/yaml")).content(TestSupport.endlessJob("sec"));
  }

  @Test
  void anonymousCallersOnlyReachHealth() throws Exception {
    assertEquals(401, status(get("/api/pools")));
    assertEquals(401, status(get("/v3/api-docs")));
    assertEquals(401, status(validate()));
    assertEquals(401, status(as("forged", get("/api/pools"))));
    assertEquals(200, status(get("/actuator/health")));
  }

  @Test
  void viewersReadButCannotChangeAnything() throws Exception {
    assertEquals(200, status(as("viewer-token", get("/api/pools"))));
    assertEquals(200, status(as("viewer-token", get("/api/jobs"))));
    assertEquals(403, status(as("viewer-token", validate())));
    assertEquals(403, status(as("viewer-token", post("/api/groups/sec/cancel"))));
  }

  @Test
  void operatorsDoEverythingAndUsersWithoutRolesNothing() throws Exception {
    assertEquals(200, status(as("operator-token", validate())));
    assertEquals(200, status(as("operator-token", get("/api/pools"))));
    assertEquals(200, status(as("operator-token", get("/actuator/metrics"))));
    assertEquals(403, status(as("nobody-token", get("/api/pools"))));
  }
}
