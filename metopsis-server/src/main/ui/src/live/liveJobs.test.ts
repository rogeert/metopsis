import { afterEach, describe, expect, it } from "vitest";
import type { JobView } from "@/api/types";
import { createJobsStore } from "@/store/jobs";
import { frame, job, until } from "@/test/jobs";
import { startLiveJobs } from "./liveJobs";

function sse(body: string): Response {
  return new Response(body, { status: 200, headers: { "content-type": "text/event-stream" } });
}

function event(type: string, id: string, j: JobView): string {
  return frame(type, id, { sequence: 0, type, at: "2026-12-06T10:00:00Z", job: j });
}

let stop: (() => void) | null = null;
afterEach(() => stop?.());

describe("live jobs", () => {
  it("loads a snapshot on the first connection and on reset only, and merges events by version", async () => {
    const bodies = [
      frame("connected", "s-1", { id: "s-1" }) + event("job-started", "s-2", job("a", 5, { status: "RUNNING" })),
      // a resumed connection: no snapshot; then the server lost our position
      frame("connected", "s-2", { id: "s-2" }) + frame("reset", "s-3", { id: "s-3" }),
    ];
    const fetch = ((_: RequestInfo | URL, init?: RequestInit) =>
      bodies.length > 0
        ? Promise.resolve(sse(bodies.shift()!))
        : new Promise<Response>((_, reject) => init?.signal?.addEventListener("abort", () => reject(new Error("aborted"))))) as typeof globalThis.fetch;
    const snapshots: JobView[][] = [
      [job("a", 4, { status: "QUEUED" }), job("b", 1)], // older than the event: must not win
      [job("a", 6, { status: "SUCCEEDED" }), job("b", 1), job("c", 1)],
    ];
    let loads = 0;
    const store = createJobsStore();
    stop = startLiveJobs(store, {
      fetch,
      token: async () => null,
      backoff: () => 1,
      loadSnapshot: async () => {
        loads++;
        return snapshots.shift() ?? [];
      },
    });

    await until(() => store.getState().jobs.c !== undefined);
    expect(loads).toBe(2);
    expect(store.getState().jobs.a.status).toBe("SUCCEEDED");
    expect(store.getState().connection).toBe("live");
    expect(Object.keys(store.getState().jobs).sort()).toEqual(["a", "b", "c"]);
  });

  it("an event that arrives before the snapshot is kept when the snapshot is older", async () => {
    let release: (jobs: JobView[]) => void = () => {};
    const store = createJobsStore();
    const fetch = (async () =>
      sse(frame("connected", "s-1", { id: "s-1" }) + event("job-progress", "s-2", job("a", 9, { status: "RUNNING" })))) as typeof globalThis.fetch;
    let first = true;
    stop = startLiveJobs(store, {
      fetch: ((input: RequestInfo | URL, init?: RequestInit) =>
        first
          ? ((first = false), fetch(input, init))
          : new Promise<Response>((_, reject) => init?.signal?.addEventListener("abort", () => reject(new Error("aborted"))))) as typeof globalThis.fetch,
      token: async () => null,
      backoff: () => 1,
      loadSnapshot: () => new Promise((resolve) => (release = resolve)),
    });
    await until(() => store.getState().jobs.a !== undefined);
    release([job("a", 3, { status: "QUEUED" })]);
    await until(() => store.getState().loaded);
    expect(store.getState().jobs.a.version).toBe(9);
  });

  it("retries a failed snapshot without waiting for a reconnect", async () => {
    const store = createJobsStore();
    let calls = 0;
    stop = startLiveJobs(store, {
      fetch: hangAfter([frame("connected", "s-1", { id: "s-1" })]),
      token: async () => null,
      backoff: () => 1,
      minHealthyMs: 0,
      loadSnapshot: async () => {
        if (++calls === 1) throw new Error("HTTP 503");
        return [job("a", 1)];
      },
    });
    await until(() => store.getState().loaded);
    expect(calls).toBe(2);
    expect(store.getState().loadError).toBeNull();
  });

  it("after a reset, re-reads unfinished jobs the snapshot no longer returns", async () => {
    const store = createJobsStore();
    const snapshots: JobView[][] = [[job("old", 1, { status: "RUNNING" }), job("done", 1, { status: "SUCCEEDED" })], []];
    const read: string[] = [];
    stop = startLiveJobs(store, {
      fetch: hangAfter([frame("connected", "s-1", { id: "s-1" }) + frame("reset", "s-5", { id: "s-5" })]),
      token: async () => null,
      backoff: () => 1,
      loadSnapshot: async () => snapshots.shift() ?? [],
      loadJob: async (id) => {
        read.push(id);
        return job(id, 2, { status: "SUCCEEDED" });
      },
    });
    await until(() => store.getState().jobs.old?.status === "SUCCEEDED");
    expect(read).toEqual(["old"]);
  });

  it("hands a refused token (401) to onUnauthorized", async () => {
    const store = createJobsStore();
    let unauthorized = 0;
    stop = startLiveJobs(store, {
      fetch: (async () => new Response("", { status: 401 })) as typeof globalThis.fetch,
      token: async () => "expired",
      backoff: () => 50,
      loadSnapshot: async () => [],
      onUnauthorized: () => unauthorized++,
    });
    await until(() => unauthorized > 0);
    expect(store.getState().connection).toBe("unauthorized");
  });
});

/** Answers with the given SSE bodies, then keeps every further connection open until aborted. */
function hangAfter(bodies: string[]): typeof globalThis.fetch {
  return ((_: RequestInfo | URL, init?: RequestInit) =>
    bodies.length > 0
      ? Promise.resolve(sse(bodies.shift()!))
      : new Promise<Response>((_, reject) => init?.signal?.addEventListener("abort", () => reject(new Error("aborted"))))) as typeof globalThis.fetch;
}
