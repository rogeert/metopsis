import type { Document } from "yaml";
import { toast } from "sonner";
import { temporal } from "zundo";
import { create } from "zustand";
import { createJSONStorage, persist, type StateStorage } from "zustand/middleware";
import type { Section } from "./model/problems";
import type { JobStep } from "./model/steps";
import { TEMPLATES } from "./model/templates";
import { edit as editText, YamlSyntaxError } from "./model/yamlDoc";

/**
 * The job builder's state. The YAML text is the source of truth: forms change it through
 * {@link BuilderState#edit}, which edits the parsed document and writes it back with its comments;
 * typing in the YAML pane replaces it. Undo/redo (zundo) cover the text only, not the view. The
 * draft is kept in the browser between visits.
 */

export type View = "form" | "split" | "yaml";

export interface BuilderState {
  text: string;
  view: View;
  section: Section;
  /** The job open in the jobs section. */
  job: number;
  /** The step of that job's editor that is shown. */
  step: JobStep;
  /** Bumped to move the YAML pane to a range of the text. */
  reveal: { from: number; to: number; at: number } | null;
  /** Values for `${name}` given at submit time (`?var=name=value`), over the file's vars. */
  overrides: { name: string; value: string }[];

  setText(text: string): void;
  /** Changes the file through its YAML document; says why when the text cannot be read. */
  edit(change: (doc: Document) => void): boolean;
  setView(view: View): void;
  setSection(section: Section): void;
  /** Opens a job at a step (its first, unless given). */
  openJob(index: number, step?: JobStep): void;
  setStep(step: JobStep): void;
  revealRange(range: [number, number]): void;
  setOverrides(overrides: BuilderState["overrides"]): void;
}

/** Browser storage that never throws: private windows keep nothing. */
const safeStorage: StateStorage = {
  getItem: (name) => {
    try {
      return localStorage.getItem(name);
    } catch {
      return null;
    }
  },
  setItem: (name, value) => {
    try {
      localStorage.setItem(name, value);
    } catch {
      /* not kept */
    }
  },
  removeItem: (name) => {
    try {
      localStorage.removeItem(name);
    } catch {
      /* nothing kept */
    }
  },
};

/** A function that records once per burst of calls; `reset()` ends the burst now. */
export type BurstFn<A extends unknown[]> = ((...args: A) => void) & { reset(): void };

/**
 * Typing would make one undo step per key. Changes less than `ms` apart are one burst, and a burst
 * is one step: only the state before its first change is recorded. Undo, redo and replacing the
 * file end the burst, so the next change is a step of its own.
 */
export function oncePerBurst<A extends unknown[]>(fn: (...args: A) => void, ms: number): BurstFn<A> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  let idle = true;
  const burst = (...args: A) => {
    if (idle) {
      idle = false;
      fn(...args);
    }
    clearTimeout(timer);
    timer = setTimeout(() => {
      idle = true;
    }, ms);
  };
  return Object.assign(burst, {
    reset() {
      clearTimeout(timer);
      idle = true;
    },
  });
}

let burst: BurstFn<never[]> | undefined;

export const useBuilder = create<BuilderState>()(
  persist(
    temporal(
      (set, get) => ({
        text: TEMPLATES[0].text,
        view: "split",
        section: "jobs",
        job: 0,
        step: "task",
        reveal: null,
        overrides: [],

        setText: (text) => {
          if (get().text !== text) set({ text });
        },
        edit: (change) => {
          try {
            set({ text: editText(get().text, change) });
            return true;
          } catch (e) {
            // one toast however many fields fail on the same unreadable text
            toast.error(e instanceof YamlSyntaxError ? e.message : `That change could not be made: ${(e as Error).message}`, { id: "builder-edit" });
            return false;
          }
        },
        setView: (view) => set({ view }),
        setSection: (section) => set({ section }),
        openJob: (job, step = "task") => set({ job, step, section: "jobs" }),
        setStep: (step) => set({ step }),
        revealRange: ([from, to]) => set({ reveal: { from, to, at: Date.now() } }),
        setOverrides: (overrides) => set({ overrides }),
      }),
      {
        partialize: (s) => ({ text: s.text }),
        equality: (a, b) => a.text === b.text,
        limit: 200,
        handleSet: (handleSet) => {
          const b = oncePerBurst(handleSet as (...args: unknown[]) => void, 600);
          burst = b as unknown as BurstFn<never[]>;
          return b as unknown as typeof handleSet;
        },
      },
    ),
    {
      name: "metopsis-builder",
      version: 1,
      storage: createJSONStorage(() => safeStorage),
      partialize: (s) => ({ text: s.text, view: s.view, section: s.section, job: s.job, overrides: s.overrides }),
    },
  ),
);

export const builderHistory = useBuilder.temporal;

/** Ends the current burst of edits: the next change is an undo step of its own. */
export function endBurst() {
  burst?.reset();
}

export function undo() {
  endBurst();
  builderHistory.getState().undo();
}

export function redo() {
  endBurst();
  builderHistory.getState().redo();
}

/** Replaces the file, as one undo step. */
export function replaceText(text: string) {
  endBurst();
  const s = useBuilder.getState();
  s.setText(text);
  useBuilder.setState({ job: 0, section: "jobs" });
  endBurst();
}
