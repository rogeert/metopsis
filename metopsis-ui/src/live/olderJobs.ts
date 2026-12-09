import type { StoreApi } from "zustand";
import type { JobView } from "@/api/types";
import type { JobsState } from "@/store/jobs";

/** Jobs fetched per "Load older jobs" click. */
export const OLDER_LIMIT = 500;

/** The id of the oldest loaded job (the cursor for `before`), or null when none is loaded. */
export function oldestJobId(jobs: Readonly<Record<string, JobView>>): string | null {
  let oldest: JobView | null = null;
  let oldestKey = "";
  for (const job of Object.values(jobs)) {
    const key = instantKey(job.createdAt);
    if (!oldest || key < oldestKey || (key === oldestKey && job.id < oldest.id)) {
      oldest = job;
      oldestKey = key;
    }
  }
  return oldest?.id ?? null;
}

/**
 * An ISO-8601 UTC instant as a string that sorts in time order. The server trims trailing
 * fraction digits ("10:00:00Z" vs "10:00:00.5Z"), so plain string order is wrong within a second;
 * Date.parse would drop the microseconds the server keeps.
 */
export function instantKey(iso: string): string {
  const match = /^(.*T\d{2}:\d{2}:\d{2})(?:\.(\d+))?Z$/.exec(iso);
  if (!match) return iso;
  return `${match[1]}.${(match[2] ?? "").padEnd(9, "0")}Z`;
}

/**
 * Fetches one page of jobs older than the oldest loaded one and merges it into the store (by
 * version, so no duplicates). `done` is true when the page was shorter than the limit. History
 * lives in the same store a reset snapshot only merges into, so it survives a reset.
 */
export async function loadOlderJobs(
  store: StoreApi<JobsState>,
  fetchPage: (before: string, limit: number) => Promise<JobView[]>,
  limit = OLDER_LIMIT,
): Promise<{ done: boolean }> {
  const before = oldestJobId(store.getState().jobs);
  if (before === null) return { done: true };
  const page = await fetchPage(before, limit);
  store.getState().merge(page);
  return { done: page.length < limit };
}
