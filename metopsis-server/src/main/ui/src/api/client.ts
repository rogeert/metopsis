import createClient, { type Middleware } from "openapi-fetch";
import { accessToken, signInAgain } from "@/auth/auth";
import type { paths } from "./schema";

/** Adds the bearer token (when the server uses OIDC) to every API call. */
const auth: Middleware = {
  async onRequest({ request }) {
    const token = await accessToken();
    if (token) {
      request.headers.set("Authorization", `Bearer ${token}`);
    }
    return request;
  },
  async onResponse({ response }) {
    if (response.status === 401) {
      void signInAgain(); // no-op without OIDC
    }
    return response;
  },
};

/** Typed client for the Metopsis REST API; paths and bodies come from the generated schema. */
export const api = createClient<paths>({ baseUrl: window.location.origin });
api.use(auth);

/** An RFC 9457 problem body, as far as the UI shows it. */
interface Problem {
  title?: string;
  detail?: string;
  problems?: { path?: string; message?: string }[];
}

/** A readable message for a failed call: the problem detail if the server sent one. */
export function describeError(error: unknown, response?: Response): string {
  const problem = (error ?? {}) as Problem;
  const lines = [problem.detail ?? problem.title ?? (response ? `HTTP ${response.status}` : String(error))];
  for (const p of problem.problems ?? []) {
    lines.push(p.path ? `${p.path}: ${p.message ?? ""}` : (p.message ?? ""));
  }
  return lines.filter(Boolean).join("\n");
}

/** Throws with a readable message unless the call succeeded; returns the data. */
export function unwrap<T>(result: { data?: T; error?: unknown; response: Response }): T {
  if (result.error !== undefined || !result.response.ok) {
    throw new Error(describeError(result.error, result.response));
  }
  return result.data as T;
}
