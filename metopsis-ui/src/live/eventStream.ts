import { EventStreamContentType, fetchEventSource } from "@microsoft/fetch-event-source";
import type { JobEventView, JobView } from "@/api/types";

/**
 * The client of `GET /api/events` (server-sent events whose data is a JobEventView).
 *
 * fetch-based rather than EventSource, so the bearer token can be sent. The library's own retry is
 * switched off (every error is rethrown) and this loop reconnects instead, because each connection
 * must ask for a fresh token, and it resumes with the last event id it saw:
 *
 * - `connected`: the stream is up; the server sends it first on every connection;
 * - `job-*`: a job changed; the data is a JobEventView;
 * - `reset`: the server no longer has the events after our `Last-Event-ID`; reload the jobs.
 *
 * The server ends a connection after `max-connection` (30 minutes by default); that is a normal
 * close, and the loop reconnects at once.
 */
export interface EventStreamHandlers {
  onConnected(): void;
  onJob(job: JobView): void;
  onReset(): void;
  /** `unauthorized`: 401, the token was refused; `forbidden`: 403, the user lacks the viewer role. */
  onStatus(status: "live" | "reconnecting" | "unauthorized" | "forbidden"): void;
}

export interface EventStreamOptions {
  url?: string;
  /** Called before every connection; null sends no Authorization header. */
  token(): Promise<string | null>;
  /** Wait before reconnect number `attempt` (0-based). */
  backoff?(attempt: number): number;
  /**
   * A connection that ends sooner than this after `connected` counts as a failure (backoff), so
   * a server that keeps dropping us (e.g. a slow client in an event flood) is not hammered with
   * reconnects and snapshot reloads. Default 2 s.
   */
  minHealthyMs?: number;
  /** For tests. */
  fetch?: typeof fetch;
}

export class HttpStatusError extends Error {
  readonly status: number;

  constructor(status: number) {
    super(`event stream: HTTP ${status}`);
    this.status = status;
  }
}

class StreamClosed extends Error {
  /** When the stream said `connected`; null if it closed before. */
  readonly connectedAt: number | null;

  constructor(connectedAt: number | null) {
    super("event stream closed");
    this.connectedAt = connectedAt;
  }
}

/** 250 ms doubling to 5 s, with jitter so many tabs don't reconnect in step. */
export function defaultBackoff(attempt: number): number {
  const base = Math.min(5000, 250 * 2 ** attempt);
  return base / 2 + Math.random() * (base / 2);
}

/** Starts the connection loop; the returned function stops it. */
export function startEventStream(handlers: EventStreamHandlers, options: EventStreamOptions): () => void {
  const abort = new AbortController();
  const url = options.url ?? "/api/events";
  const backoff = options.backoff ?? defaultBackoff;
  const minHealthyMs = options.minHealthyMs ?? 2000;
  let lastEventId: string | null = null;
  let failures = 0;

  async function connectOnce(): Promise<void> {
    let connectedAt: number | null = null;
    const headers: Record<string, string> = {};
    const token = await options.token();
    if (token) {
      headers.Authorization = `Bearer ${token}`;
    }
    if (lastEventId) {
      headers["Last-Event-ID"] = lastEventId;
    }
    await fetchEventSource(url, {
      signal: abort.signal,
      headers,
      fetch: options.fetch,
      // keep the stream while the tab is hidden; otherwise the library reconnects with stale headers
      openWhenHidden: true,
      async onopen(response) {
        const type = response.headers.get("content-type") ?? "";
        if (!response.ok || !type.startsWith(EventStreamContentType)) {
          throw new HttpStatusError(response.status);
        }
      },
      onmessage(message) {
        if (message.id) {
          lastEventId = message.id;
        }
        if (message.event === "connected") {
          connectedAt = Date.now();
          handlers.onStatus("live");
          handlers.onConnected();
        } else if (message.event === "reset") {
          handlers.onReset();
        } else if (message.event.startsWith("job-")) {
          handlers.onJob((JSON.parse(message.data) as JobEventView).job);
        }
      },
      onclose() {
        throw new StreamClosed(connectedAt);
      },
      onerror(error) {
        throw error; // no library retry: the loop below reconnects with a fresh token
      },
    });
  }

  void (async () => {
    while (!abort.signal.aborted) {
      try {
        await connectOnce();
      } catch (error) {
        if (abort.signal.aborted) {
          return;
        }
        if (error instanceof StreamClosed && error.connectedAt !== null) {
          if (Date.now() - error.connectedAt >= minHealthyMs) {
            failures = 0;
            continue; // a normal end (max-connection): resume at once
          }
          // up, but dropped at once: resume, after a pause
        } else {
          const status = error instanceof HttpStatusError ? error.status : 0;
          handlers.onStatus(status === 401 ? "unauthorized" : status === 403 ? "forbidden" : "reconnecting");
        }
        await sleep(backoff(failures++), abort.signal);
      }
    }
  })();
  return () => abort.abort();
}

function sleep(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve) => {
    const timer = setTimeout(resolve, ms);
    signal.addEventListener("abort", () => {
      clearTimeout(timer);
      resolve();
    }, { once: true });
  });
}
