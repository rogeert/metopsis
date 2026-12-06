import { UserManager, WebStorageStateStore } from "oidc-client-ts";
import type { UiConfigView } from "@/api/types";

/**
 * Login for the `oidc` server profile: authorization code + PKCE against the issuer named by the
 * public `/api/ui-config`. Without OIDC (the default profile) every function here is a no-op and
 * requests go out without a token.
 *
 * Tokens live in sessionStorage (per tab, gone when it closes). Refresh tokens renew them in the
 * background; when that is impossible the next `accessToken()` redirects to the login page.
 */

let manager: UserManager | null = null;
let configured: Promise<void> | null = null;
let renewing: Promise<string | null> | null = null;
let redirecting = false;

export const CALLBACK_PATH = "/callback";

/** Loads `/api/ui-config` once; must finish before anything calls the API. */
export function initAuth(): Promise<void> {
  configured ??= (async () => {
    const response = await fetch("/api/ui-config", { headers: { Accept: "application/json" } });
    if (!response.ok) {
      throw new Error(`GET /api/ui-config: HTTP ${response.status}`);
    }
    const config = (await response.json()) as UiConfigView;
    if (config.oidc) {
      manager = new UserManager({
        authority: config.oidc.authority,
        client_id: config.oidc.clientId,
        scope: config.oidc.scope,
        redirect_uri: window.location.origin + CALLBACK_PATH,
        post_logout_redirect_uri: window.location.origin + "/",
        response_type: "code",
        automaticSilentRenew: true,
        userStore: new WebStorageStateStore({ store: window.sessionStorage }),
      });
    }
  })();
  return configured;
}

export function authEnabled(): boolean {
  return manager !== null;
}

/** The bearer token for the next request, or null when the server has no authentication. */
export async function accessToken(): Promise<string | null> {
  if (!manager) {
    return null;
  }
  const user = await manager.getUser();
  if (user && !user.expired) {
    return user.access_token;
  }
  if (user?.refresh_token) {
    // one renewal for all callers: with refresh-token rotation a second use of the same refresh
    // token is rejected (and may end the session)
    renewing ??= manager
      .signinSilent()
      .then((renewed) => (renewed && !renewed.expired ? renewed.access_token : null))
      .catch(() => null) // refresh token expired or revoked
      .finally(() => (renewing = null));
    const token = await renewing;
    if (token) {
      return token;
    }
  }
  await login();
  return null;
}

/** The server refused a token we thought valid (revoked, clock skew): drop it, sign in again. */
export async function signInAgain(): Promise<void> {
  if (!manager) return;
  await manager.removeUser();
  await login();
}

/**
 * Where to go after login: a path of this app only. The state comes from our own sessionStorage,
 * but nothing may resolve to another origin (`//x`, `/\x`, `https://x`).
 */
export function safeReturnPath(target: unknown, origin = window.location.origin): string {
  if (typeof target !== "string" || !target.startsWith("/")) return "/";
  try {
    const url = new URL(target, origin);
    return url.origin === origin ? url.pathname + url.search + url.hash : "/";
  } catch {
    return "/";
  }
}

export async function currentUserName(): Promise<string | null> {
  const user = await manager?.getUser();
  return user?.profile.preferred_username ?? user?.profile.name ?? null;
}

/** Redirects to the identity provider; comes back to the current page through /callback. */
export async function login(): Promise<void> {
  if (!manager || redirecting) return; // several 401s at once: one redirect
  redirecting = true;
  await manager.signinRedirect({ state: window.location.pathname + window.location.search + window.location.hash });
}

export async function logout(): Promise<void> {
  await manager?.signoutRedirect();
}

/** Completes the login on /callback and returns the path to go back to. */
export async function completeLogin(): Promise<string> {
  if (!manager) {
    return "/";
  }
  const user = await manager.signinRedirectCallback();
  return safeReturnPath(user.state);
}
