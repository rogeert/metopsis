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

export function isTerminal(state: JobState): boolean {
  return TERMINAL.has(state);
}
