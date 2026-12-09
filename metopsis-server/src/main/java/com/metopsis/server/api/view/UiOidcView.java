package com.metopsis.server.api.view;

import java.util.Objects;

/**
 * The OpenID Connect client the UI logs in with (authorization code + PKCE, a public client).
 *
 * @param authority the issuer URL, e.g. {@code https://keycloak.example.com/realms/media}
 * @param clientId the public client registered for the UI
 * @param scope requested scopes, space-separated
 */
public record UiOidcView(String authority, String clientId, String scope) {

  public UiOidcView {
    Objects.requireNonNull(authority, "authority");
    Objects.requireNonNull(clientId, "clientId");
    Objects.requireNonNull(scope, "scope");
  }
}
