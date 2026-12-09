// Short names for the generated schema types (schema.d.ts is generated from openapi.json by
// `npm run generate`; never hand-write DTO types).
import type { components } from "./schema";

type Schemas = components["schemas"];

export type JobView = Schemas["JobView"];
export type JobState = JobView["status"];
export type JobEventView = Schemas["JobEventView"];
export type SubmissionView = Schemas["SubmissionView"];
export type ValidationView = Schemas["ValidationView"];
export type PlanView = Schemas["PlanView"];
export type LogLineView = Schemas["LogLineView"];
export type PoolView = Schemas["PoolView"];
export type UiConfigView = Schemas["UiConfigView"];
export type UiOidcView = Schemas["UiOidcView"];
export type LibraryView = Schemas["LibraryView"];
export type LayoutTemplatesView = Schemas["LayoutTemplatesView"];
export type SourceRootView = Schemas["SourceRootView"];
export type SourceListingView = Schemas["SourceListingView"];
export type SourceEntryView = Schemas["SourceEntryView"];
export type SourceView = Schemas["SourceView"];
export type StreamView = Schemas["StreamView"];
export type TitleView = Schemas["TitleView"];
export type PlacementRequest = Schemas["PlacementRequest"];
export type PlacementView = Schemas["PlacementView"];
export type FolderRequest = Schemas["FolderRequest"];
export type PlaybackView = Schemas["PlaybackView"];
export type PlaybackPackageView = Schemas["PlaybackPackageView"];
export type PlaybackLinkRequest = Schemas["PlaybackLinkRequest"];
export type PlaybackLinkView = Schemas["PlaybackLinkView"];
export type PlaybackCheckView = Schemas["PlaybackCheckView"];

export const JOB_STATES: readonly JobState[] = [
  "WAITING",
  "QUEUED",
  "RUNNING",
  "SUCCEEDED",
  "FAILED",
  "CANCELLED",
  "SKIPPED",
];

const TERMINAL: ReadonlySet<JobState> = new Set(["SUCCEEDED", "FAILED", "CANCELLED", "SKIPPED"]);

/** The job's scheduled start while it is still ahead, or null: waiting or queued for a later time. */
export function scheduledFor(job: Pick<JobView, "status" | "startAt">, now = Date.now()): string | null {
  if (job.status !== "QUEUED" && job.status !== "WAITING") return null;
  return job.startAt && Date.parse(job.startAt) > now ? job.startAt : null;
}

export function isTerminal(state: JobState): boolean {
  return TERMINAL.has(state);
}
