package com.metopsis.server.api.view;

/**
 * What the browser UI needs before it can call anything else, served without authentication.
 *
 * @param oidc where to log in; {@code null} when the server runs without authentication
 */
public record UiConfigView(@Nullable UiOidcView oidc) {}
