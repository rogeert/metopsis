import { afterEach, describe, expect, it } from "vitest";
import type { JobView } from "@/api/types";
import { frame, job, until } from "@/test/jobs";
import { type EventStreamHandlers, startEventStream } from "./eventStream";

type Reply = string | number | "hang";

/**
 * A fetch that answers each connection with the next reply: an SSE body (the stream then ends, as
 * when the server closes it), an HTTP status, or "hang" (stays open until aborted).
 */
function fakeServer(replies: Reply[]) {
  const requests: Record<string, string>[] = [];
  const fetch = (async (_input: RequestInfo | URL, init?: RequestInit) => {
    requests.push(Object.fromEntries(Object.entries((init?.headers ?? {}) as Record<string, string>).map(([k, v]) => [k.toLowerCase(), v])));
    const reply = replies.shift() ?? "hang";
    if (reply === "hang") {
      return new Promise<Response>((_, reject) =>
        init?.signal?.addEventListener("abort", () => reject(new DOMException("aborted", "AbortError"))),
      );
    }
    if (typeof reply === "number") {
      return new Response("{}", { status: reply, headers: { "content-type": "application/problem+json" } });
    }
    return new Response(reply, { status: 200, headers: { "content-type": "text/event-stream" } });
  }) as typeof globalThis.fetch;
  return { fetch, requests };
}

function recorder() {
  const log: string[] = [];
  const jobs: JobView[] = [];
  const handlers: EventStreamHandlers = {
    onConnected: () => log.push("connected"),
    onJob: (j) => {
      jobs.push(j);
      log.push(`job ${j.id}@${j.version}`);
    },
    onReset: () => log.push("reset"),
    onStatus: (s) => log.push(`status ${s}`),
  };
  return { log, jobs, handlers };
}

let stop: (() => void) | null = null;
afterEach(() => stop?.());

describe("event stream", () => {
  it("dispatches events, then resumes after a close with the last id and a fresh token", async () => {
    const server = fakeServer([
      frame("connected", "s-1", { id: "s-1" }) +
        frame("job-started", "s-2", { sequence: 2, type: "job-started", at: "2026-12-06T10:00:00Z", job: job("a", 2) }),
      frame("connected", "s-2", { id: "s-2" }) + frame("reset", "s-9", { id: "s-9" }),
    ]);
    const r = recorder();
    let tokens = 0;
    stop = startEventStream(r.handlers, { fetch: server.fetch, token: async () => `t${++tokens}`, backoff: () => 1, minHealthyMs: 0 });

    await until(() => server.requests.length === 3);
    expect(r.log).toEqual(["status live", "connected", "job a@2", "status live", "connected", "reset"]);
    expect(server.requests[0].authorization).toBe("Bearer t1");
    expect(server.requests[0]["last-event-id"]).toBeUndefined();
    expect(server.requests[1].authorization).toBe("Bearer t2");
    expect(server.requests[1]["last-event-id"]).toBe("s-2");
    expect(server.requests[2]["last-event-id"]).toBe("s-9");
  });

  it("backs off on errors, says unauthorized on 401, and stops when asked", async () => {
    const server = fakeServer([503, 401, frame("connected", "s-1", { id: "s-1" })]);
    const r = recorder();
    const waits: number[] = [];
    stop = startEventStream(r.handlers, {
      fetch: server.fetch,
      token: async () => null,
      minHealthyMs: 0,
      backoff: (attempt) => {
        waits.push(attempt);
        return 1;
      },
    });
    await until(() => r.log.includes("connected"));
    expect(r.log.slice(0, 2)).toEqual(["status reconnecting", "status unauthorized"]);
    expect(waits).toEqual([0, 1]);
    expect(server.requests[0].authorization).toBeUndefined();

    // the stream above ends after "connected": a healthy close reconnects without waiting
    await until(() => server.requests.length === 4);
    expect(waits).toEqual([0, 1]);
    stop();
    stop = null;
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(server.requests.length).toBe(4);
  });

  it("a stream that closes before saying connected is an error, not a tight loop", async () => {
    const server = fakeServer([": keep-alive\n\n", ": keep-alive\n\n"]);
    const r = recorder();
    const waits: number[] = [];
    stop = startEventStream(r.handlers, {
      fetch: server.fetch,
      token: async () => null,
      backoff: (attempt) => {
        waits.push(attempt);
        return 1;
      },
    });
    await until(() => server.requests.length === 3);
    expect(waits).toEqual([0, 1]);
    expect(r.log).toEqual(["status reconnecting", "status reconnecting"]);
  });

  it("a connection dropped right after connecting backs off, and 403 is not 401", async () => {
    const server = fakeServer([frame("connected", "s-1", { id: "s-1" }), frame("connected", "s-2", { id: "s-2" }), 403]);
    const r = recorder();
    const waits: number[] = [];
    stop = startEventStream(r.handlers, {
      fetch: server.fetch,
      token: async () => null,
      minHealthyMs: 60_000,
      backoff: (attempt) => {
        waits.push(attempt);
        return 1;
      },
    });
    await until(() => server.requests.length === 4);
    expect(waits).toEqual([0, 1, 2]);
    expect(r.log).toEqual(["status live", "connected", "status live", "connected", "status forbidden"]);
  });
});
