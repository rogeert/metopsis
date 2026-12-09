import { useMemo } from "react";
import { useShallow } from "zustand/react/shallow";
import { check, type Checked, jobIndexOf, type Section, sectionOf } from "./model/problems";
import { useBuilder } from "./store";

let cache: { key: string; checked: Checked } | null = null;
let lastReadable: unknown = null;

/**
 * The parsed file and its problems, computed once per text however many fields ask.
 *
 * @param provided the names of the variables given at submit time
 */
export function checkedOf(text: string, provided: readonly string[] = []): Checked {
  const key = provided.join("\u0000") + "\u0001" + text;
  if (cache?.key !== key) {
    cache = { key, checked: check(text, provided) };
    if (cache.checked.value !== null) lastReadable = cache.checked.value;
  }
  return cache.checked;
}

export function useChecked(): Checked {
  const text = useBuilder((s) => s.text);
  const provided = useBuilder(useShallow((s) => s.overrides.map((o) => o.name.trim()).filter(Boolean)));
  return checkedOf(text, provided);
}

/**
 * The parsed file the forms show: while the YAML cannot be read, the last readable value, so the
 * forms do not flash empty during a typo.
 */
export function useValue(): unknown {
  useChecked();
  return lastReadable;
}

/** Errors per section and per job, for the badges of the navigation. */
export function useErrorCounts() {
  const { problems } = useChecked();
  return useMemo(() => {
    const sections = new Map<Section, number>();
    const jobs = new Map<number, number>();
    for (const p of problems) {
      if (p.severity !== "error") continue;
      const section = sectionOf(p.path);
      sections.set(section, (sections.get(section) ?? 0) + 1);
      const job = jobIndexOf(p.path);
      if (job !== undefined) jobs.set(job, (jobs.get(job) ?? 0) + 1);
    }
    return { sections, jobs, total: problems.filter((p) => p.severity === "error").length };
  }, [problems]);
}
