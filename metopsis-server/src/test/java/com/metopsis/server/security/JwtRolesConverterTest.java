package com.metopsis.server.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class JwtRolesConverterTest {

  private static Jwt jwt(Map<String, Object> claims) {
    Jwt.Builder b = Jwt.withTokenValue("t").header("alg", "none").subject("sub-1");
    claims.forEach(b::claim);
    return b.build();
  }

  private static Set<String> authorities(AbstractAuthenticationToken token) {
    return token.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
  }

  @Test
  void readsRolesAtANestedPath() {
    AbstractAuthenticationToken token =
        new JwtRolesConverter("realm_access.roles")
            .convert(jwt(Map.of("realm_access", Map.of("roles", List.of("viewer", "operator", "offline_access")),
                "preferred_username", "ada")));
    assertEquals(Set.of("ROLE_viewer", "ROLE_operator", "ROLE_offline_access"), authorities(token));
    assertEquals("ada", token.getName());
  }

  @Test
  void flatClaimsSingleValuesAndMissingClaims() {
    assertEquals(Set.of("ROLE_operator"), authorities(new JwtRolesConverter("roles").convert(jwt(Map.of("roles", "operator")))));
    AbstractAuthenticationToken none = new JwtRolesConverter("realm_access.roles").convert(jwt(Map.of("other", 1)));
    assertEquals(Set.of(), authorities(none));
    assertEquals("sub-1", none.getName());
    assertEquals(Set.of(), authorities(new JwtRolesConverter("a.b").convert(jwt(Map.of("a", "not-a-map")))));
  }
}
