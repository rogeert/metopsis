import { toast } from "sonner";
import { create } from "zustand";
import { api, unwrap } from "@/api/client";
import type { ValidationView } from "@/api/types";
import { jobsStore } from "@/store/jobs";
import { type BuilderState, useBuilder } from "./store";

/**
 * Dry run and submit of the builder's file. The server is the real check: it parses the file,
 * probes every HLS input and plans the ladder, without running anything (dry run). A result
 * describes one text with one set of variables: editing either drops it, and a reply that comes
 * back after an edit (or after a newer request) is ignored.
 */

interface SubmissionState {
  busy: "dry-run" | "submit" | null;
  plan: ValidationView | null;
  /** The text and variables the plan or the error belongs to. */
  key: string | null;
  error: string | null;
  dryRun(): Promise<void>;
  /** @return the group submitted (for navigation), or undefined if the server refused or was busy */
  submit(): Promise<{ group: string | null } | undefined>;
}

const keyOf = ({ text, overrides }: Pick<BuilderState, "text" | "overrides">) => JSON.stringify([text, overrides]);

/** Whether the server's dry run passed for exactly the current text and variables. */
export function dryRunPassed(s: Pick<SubmissionState, "plan" | "key">, builder: Pick<BuilderState, "text" | "overrides">): boolean {
  return s.plan !== null && s.key === keyOf(builder);
}

/** Bumped by every request: only the latest one may write its result. */
let latest = 0;

function request() {
  const builder = useBuilder.getState();
  return {
    key: keyOf(builder),
    init: {
      body: builder.text as never,
      bodySerializer: (body: unknown) => body as string,
      headers: { "Content-Type": "application/yaml" },
      params: { query: { var: builder.overrides.filter((o) => o.name.trim()).map((o) => `${o.name.trim()}=${o.value}`) } },
    },
  };
}

function message(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}

export const useSubmission = create<SubmissionState>()((set, get) => ({
  busy: null,
  plan: null,
  key: null,
  error: null,
  async dryRun() {
    if (get().busy) return;
    const { key, init } = request();
    const id = ++latest;
    const current = () => id === latest && key === keyOf(useBuilder.getState());
    set({ busy: "dry-run", error: null });
    try {
      const plan = unwrap(await api.POST("/api/jobs:validate", init));
      if (current()) set({ plan, key });
    } catch (e) {
      if (current()) set({ plan: null, key, error: message(e) });
    } finally {
      if (id === latest) set({ busy: null });
    }
  },
  async submit() {
    if (get().busy) return undefined;
    const { key, init } = request();
    const id = ++latest;
    set({ busy: "submit", error: null });
    try {
      const result = unwrap(await api.POST("/api/jobs", init));
      jobsStore.getState().merge(result.jobs);
      result.warnings.forEach((w) => toast.warning(w));
      toast.success(`${result.jobs.length} ${result.jobs.length === 1 ? "job" : "jobs"} submitted`);
      return { group: result.group ?? null };
    } catch (e) {
      if (id === latest && key === keyOf(useBuilder.getState())) set({ error: message(e), key, plan: null });
      return undefined;
    } finally {
      if (id === latest) set({ busy: null });
    }
  },
}));

// a plan or an error describes one text: forget it when the text or the variables change
useBuilder.subscribe((s, prev) => {
  if (s.text !== prev.text || s.overrides !== prev.overrides) {
    const current = useSubmission.getState();
    if (current.plan || current.error) useSubmission.setState({ plan: null, error: null, key: null });
  }
});
