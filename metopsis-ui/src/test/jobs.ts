import type { JobView } from "@/api/types";

/** A complete JobView for tests; every field the contract requires. */
export function job(id: string, version: number, overrides: Partial<JobView> = {}): JobView {
  return {
    id,
    group: "g",
    name: id,
    status: "QUEUED",
    priority: 50,
    pool: "cpu",
    labels: {},
    attempt: 1,
    maxAttempts: 1,
    dependsOn: [],
    cancelRequested: false,
    createdAt: "2026-12-06T10:00:00Z",
    updatedAt: "2026-12-06T10:00:00Z",
    queuedAt: null,
    startedAt: null,
    finishedAt: null,
    notBefore: null,
    startAt: null,
    worker: null,
    error: null,
    progress: null,
    task: { type: "ffmpeg", payload: {} },
    version,
    ...overrides,
  };
}

/** A server-sent event frame, as the server writes it. */
export function frame(event: string, id: string, data: unknown): string {
  return `id:${id}\nevent:${event}\ndata:${JSON.stringify(data)}\n\n`;
}

/** Resolves once `condition` holds; polls the microtask/timer queue, fails after `ms`. */
export async function until(condition: () => boolean, ms = 2000): Promise<void> {
  const deadline = Date.now() + ms;
  while (!condition()) {
    if (Date.now() > deadline) throw new Error("condition not met in time");
    await new Promise((r) => setTimeout(r, 5));
  }
}
