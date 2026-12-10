import { createStore, useStore } from "zustand";
import type { JobView } from "@/api/types";

/** State of the one event-stream connection, for the header indicator. */
export type Connection = "connecting" | "live" | "reconnecting" | "unauthorized" | "forbidden";

export interface JobsState {
  /** Every job the UI knows, by id. */
  jobs: Readonly<Record<string, JobView>>;
  /** The first snapshot arrived. */
  loaded: boolean;
  /** Why the last snapshot failed, until the next one succeeds. */
  loadError: string | null;
  connection: Connection;
  /**
   * Merges jobs by id. A job replaces the known one only when its `version` is higher: events and
   * snapshots race (a snapshot fetched before an event can arrive after it), and the version is
   * the order the server changed them in.
   */
  merge(jobs: readonly JobView[]): void;
  snapshotLoaded(jobs: readonly JobView[]): void;
  snapshotFailed(message: string): void;
  setConnection(connection: Connection): void;
}

/**
 * The jobs store: filled from `GET /api/jobs`, patched by the event stream. Created per call so
 * tests get a fresh one; the app uses {@link jobsStore}.
 */
export function createJobsStore() {
  return createStore<JobsState>()((set) => ({
    jobs: {},
    loaded: false,
    loadError: null,
    connection: "connecting",
    merge: (incoming) => set((state) => mergeJobs(state, incoming)),
    snapshotLoaded: (incoming) =>
      set((state) => ({ ...mergeJobs(state, incoming), loaded: true, loadError: null })),
    snapshotFailed: (message) => set({ loadError: message }),
    setConnection: (connection) => set({ connection }),
  }));
}

function mergeJobs(state: JobsState, incoming: readonly JobView[]): Pick<JobsState, "jobs"> | JobsState {
  let next: Record<string, JobView> | null = null;
  for (const job of incoming) {
    const known = (next ?? state.jobs)[job.id];
    if (known && known.version >= job.version) {
      continue;
    }
    next ??= { ...state.jobs };
    next[job.id] = job;
  }
  // nothing newer: keep the same object, so selectors don't re-render
  return next ? { jobs: next } : state;
}

export const jobsStore = createJobsStore();

export function useJobs<T>(selector: (state: JobsState) => T): T {
  return useStore(jobsStore, selector);
}
