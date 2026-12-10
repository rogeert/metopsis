import type { StoreApi } from "zustand";
import { isTerminal, type JobView } from "@/api/types";
import type { JobsState } from "@/store/jobs";
import { defaultBackoff, type EventStreamOptions, startEventStream } from "./eventStream";

/** The most jobs one list call returns (the server's maximum). */
export const SNAPSHOT_LIMIT = 1000;

/** How long job events are collected before one store update; progress events come in bursts. */
export const FLUSH_MS = 100;

/** At most this many stale jobs are re-read one by one after a reset. */
export const STALE_REFRESH_LIMIT = 200;

export interface LiveJobsOptions extends EventStreamOptions {
  /**
   * The snapshot: the newest jobs plus every unfinished one (main.tsx makes two list calls), so
   * a reset cannot leave a running job behind just because it is old.
   */
  loadSnapshot(): Promise<JobView[]>;
  /** One job by id; null when the server no longer has it. */
  loadJob?(id: string): Promise<JobView | null>;
  /** The server refused the token (401): sign in again. */
  onUnauthorized?(): void;
}

/**
 * Keeps the jobs store current: one event stream, plus a snapshot on the first connection and on
 * every `reset`. A reconnect that resumes with Last-Event-ID needs no snapshot: the server replays
 * what was missed. A failed snapshot is retried with backoff. Returns the function that stops it.
 */
export function startLiveJobs(store: StoreApi<JobsState>, options: LiveJobsOptions): () => void {
  const backoff = options.backoff ?? defaultBackoff;
  const pending = new Map<string, JobView>();
  let flushTimer: ReturnType<typeof setTimeout> | null = null;
  let retryTimer: ReturnType<typeof setTimeout> | null = null;
  let snapshotLoaded = false;
  let loading = false;
  let reloadAgain = false;
  let failures = 0;
  let stopped = false;

  function flush() {
    flushTimer = null;
    if (pending.size > 0) {
      const jobs = [...pending.values()];
      pending.clear();
      store.getState().merge(jobs);
    }
  }

  /** Jobs the store still shows as unfinished that the snapshot did not return: re-read them. */
  async function refreshStale(snapshot: readonly JobView[]) {
    if (!options.loadJob) return;
    const returned = new Set(snapshot.map((j) => j.id));
    const stale = Object.values(store.getState().jobs)
      .filter((j) => !isTerminal(j.status) && !returned.has(j.id))
      .slice(0, STALE_REFRESH_LIMIT);
    const fresh = await Promise.all(stale.map((j) => options.loadJob!(j.id).catch(() => null)));
    if (!stopped) store.getState().merge(fresh.filter((j): j is JobView => j !== null));
  }

  async function loadSnapshot() {
    if (loading) {
      reloadAgain = true; // a reset arrived meanwhile: what is loading may predate it
      return;
    }
    loading = true;
    try {
      const jobs = await options.loadSnapshot();
      if (stopped) return;
      const first = !snapshotLoaded;
      snapshotLoaded = true;
      failures = 0;
      store.getState().snapshotLoaded(jobs);
      if (!first) await refreshStale(jobs);
    } catch (error) {
      if (stopped) return;
      store.getState().snapshotFailed(error instanceof Error ? error.message : String(error));
      retryTimer = setTimeout(() => {
        retryTimer = null;
        void loadSnapshot();
      }, backoff(failures++));
    } finally {
      loading = false;
    }
    if (reloadAgain && !stopped) {
      reloadAgain = false;
      void loadSnapshot();
    }
  }

  const stopStream = startEventStream(
    {
      onConnected() {
        if (!snapshotLoaded && retryTimer === null) void loadSnapshot();
      },
      onJob(job) {
        const queued = pending.get(job.id);
        if (!queued || queued.version < job.version) pending.set(job.id, job);
        flushTimer ??= setTimeout(flush, FLUSH_MS);
      },
      onReset() {
        void loadSnapshot();
      },
      onStatus(status) {
        store.getState().setConnection(status);
        if (status === "unauthorized") options.onUnauthorized?.();
      },
    },
    options,
  );

  return () => {
    stopped = true;
    stopStream();
    if (flushTimer) clearTimeout(flushTimer);
    if (retryTimer) clearTimeout(retryTimer);
  };
}
