package com.metopsis.server.security;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Turns the roles found at a dotted claim path (e.g. Keycloak's {@code realm_access.roles}) into
 * {@code ROLE_<name>} authorities. The principal name is {@code preferred_username} when present,
 * else the subject.
 */
public final class JwtRolesConverter implements Converter<Jwt, AbstractAuthenticationToken> {

  private final List<String> path;

  public JwtRolesConverter(String claimPath) {
    this.path = List.of(claimPath.split("\\."));
  }

  @Override
  public AbstractAuthenticationToken convert(Jwt jwt) {
    List<GrantedAuthority> authorities =
        roles(jwt).stream().<GrantedAuthority>map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList();
    String name = jwt.hasClaim("preferred_username") ? jwt.getClaimAsString("preferred_username") : jwt.getSubject();
    return new JwtAuthenticationToken(jwt, authorities, name);
  }

  private List<String> roles(Jwt jwt) {
    Object node = jwt.getClaims();
    for (String key : path) {
      if (!(node instanceof Map<?, ?> map)) {
        return List.of();
      }
      node = map.get(key);
    }
    if (node instanceof Collection<?> values) {
      return values.stream().filter(String.class::isInstance).map(String.class::cast).toList();
    }
    return node instanceof String single ? List.of(single) : List.of();
  }
}
