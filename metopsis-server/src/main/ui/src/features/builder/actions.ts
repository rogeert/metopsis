import { toast } from "sonner";
import { wouldCycle } from "@/components/graph/layout";
import { dependsOnOf, type JobKind, jobsOf, newJob, packagesOf, taskOf, type TaskType, taskTypeOf, TRACK_TYPES } from "./model/jobFile";
import { jobIndexOf, type Problem, sectionOf } from "./model/problems";
import { stepOfProblem } from "./model/steps";
import { EMPTY, TEMPLATES } from "./model/templates";
import { appendIn, deleteIn, moveItem, nodeAt, parse, setIn } from "./model/yamlDoc";
import { replaceText, undo, useBuilder } from "./store";
import { checkedOf } from "./useJobFile";

/** What the builder's buttons, menus and palette do: one place, outside the components. */

function jobIds(): string[] {
  return jobsOf(checkedOf(useBuilder.getState().text).value).map((j) => (typeof j.id === "string" ? j.id : ""));
}

export function addJob(kind: JobKind) {
  const job = newJob(kind, jobIds(), packagesOf(checkedOf(useBuilder.getState().text).value));
  let index = -1;
  if (useBuilder.getState().edit((doc) => (index = appendIn(doc, ["jobs"], job)))) {
    useBuilder.getState().openJob(index);
  }
}

export function duplicateJob(i: number) {
  const ids = jobIds();
  const source = jobsOf(checkedOf(useBuilder.getState().text).value)[i];
  if (!source) return;
  let id = `${ids[i] || "job"}-copy`;
  for (let n = 2; ids.includes(id); n++) id = `${ids[i] || "job"}-copy-${n}`;
  const output = taskOf(source).output;
  const done = useBuilder.getState().edit((doc) => {
    // a copy of the node keeps the comments of the original
    const node = nodeAt(doc, ["jobs", i]);
    const jobs = nodeAt(doc, ["jobs"]) as { items: unknown[] } | undefined;
    if (!node || !jobs) return;
    jobs.items.splice(i + 1, 0, (node as { clone(): unknown }).clone());
    setIn(doc, ["jobs", i + 1, "id"], id);
    // two jobs writing the same folder would overwrite each other
    if (typeof output === "string" && output) setIn(doc, ["jobs", i + 1, "task", "output"], `${output.replace(/\/+$/, "")}-copy`);
  });
  if (done) useBuilder.getState().openJob(i + 1);
}

export function removeJob(i: number) {
  const ids = jobIds();
  const id = ids[i];
  const done = useBuilder.getState().edit((doc) => {
    deleteIn(doc, ["jobs", i]);
    // jobs that waited for it no longer can: drop the reference rather than leave a broken one
    jobsOf(doc.toJS()).forEach((job, k) => {
      const d = job.dependsOn;
      const deps = Array.isArray(d) ? d.map(String) : typeof d === "string" || typeof d === "number" ? [String(d)] : [];
      if (id && deps.includes(id)) {
        const rest = deps.filter((d) => d !== id);
        if (rest.length) setIn(doc, ["jobs", k, "dependsOn"], rest, { flow: true });
        else deleteIn(doc, ["jobs", k, "dependsOn"]);
      }
    });
  });
  if (!done) return;
  useBuilder.setState({ job: Math.max(0, Math.min(i, ids.length - 2)) });
  if (id) toast(`Removed ${id}`, { action: { label: "Undo", onClick: undo } });
}

export function moveJob(i: number, by: -1 | 1) {
  if (useBuilder.getState().edit((doc) => moveItem(doc, ["jobs"], i, i + by))) {
    useBuilder.setState({ job: Math.max(0, Math.min(i + by, jobIds().length - 1)) });
  }
}

/**
 * Changes the type of a job's task: what the new type cannot use is dropped. A job turned into a
 * track job is pointed at a package of the file (and waits for it) unless it already has an output.
 */
export function setTaskType(i: number, type: TaskType) {
  const value = checkedOf(useBuilder.getState().text).value;
  const packages = packagesOf(value).filter((p) => p.index !== i);
  const fresh = newJob(type, [], packages);
  useBuilder.getState().edit((doc) => {
    const task = (doc.toJS() as { jobs?: { task?: Record<string, unknown> }[] }).jobs?.[i]?.task ?? {};
    const keep = type === "ffmpeg" ? [] : TRACK_TYPES.includes(type) ? ["input"] : ["input", "output"];
    const next: Record<string, unknown> = { ...(fresh.task as Record<string, unknown>) };
    for (const key of keep) if (typeof task[key] === "string") next[key] = task[key];
    setIn(doc, ["jobs", i, "task"], next);
    const added = waitsToAdd(value, i, (fresh.dependsOn as string[] | undefined) ?? []);
    if (added.length) setIn(doc, ["jobs", i, "dependsOn"], [...dependsOnOf(jobsOf(value)[i] ?? {}), ...added], { flow: true });
  });
}

/**
 * The jobs among `wanted` that job `i` does not wait for yet and can: waiting for a package whose
 * job already waits for this one would close a cycle, so that link is left to the user (the
 * builder then shows why the track job cannot run).
 */
function waitsToAdd(value: unknown, i: number, wanted: string[]): string[] {
  const jobs = jobsOf(value);
  const id = typeof jobs[i]?.id === "string" ? (jobs[i].id as string) : "";
  const deps = dependsOnOf(jobs[i] ?? {});
  const items = jobs.map((j) => ({ id: typeof j.id === "string" ? j.id : "", dependsOn: dependsOnOf(j) }));
  return wanted.filter((d) => {
    if (deps.includes(d)) return false;
    // `id` waiting for `d` closes a cycle when `d` already waits for `id`
    if (id && wouldCycle(items, d, id)) {
      toast.warning(`${id} cannot wait for ${d}: ${d} already waits for ${id}`);
      return false;
    }
    return true;
  });
}

/** `to` waits for `from` (graph connections): refused with a reason when it would close a cycle. */
export function addDependency(from: string, to: string): boolean {
  const jobs = jobsOf(checkedOf(useBuilder.getState().text).value);
  const items = jobs.map((j) => ({ id: typeof j.id === "string" ? j.id : "", dependsOn: dependsOnOf(j) }));
  const target = items.findIndex((j) => j.id === to);
  if (target < 0 || !from || items[target].dependsOn.includes(from)) return false;
  if (wouldCycle(items, from, to)) {
    toast.error(`${to} cannot wait for ${from}: ${from} already waits for ${to}`);
    return false;
  }
  return useBuilder.getState().edit((doc) => setIn(doc, ["jobs", target, "dependsOn"], [...items[target].dependsOn, from], { flow: true }));
}

/** `to` no longer waits for `from`. */
export function removeDependency(from: string, to: string): boolean {
  const jobs = jobsOf(checkedOf(useBuilder.getState().text).value);
  const target = jobs.findIndex((j) => j.id === to);
  if (target < 0) return false;
  const rest = dependsOnOf(jobs[target]).filter((d) => d !== from);
  return useBuilder.getState().edit((doc) => {
    if (rest.length) setIn(doc, ["jobs", target, "dependsOn"], rest, { flow: true });
    else deleteIn(doc, ["jobs", target, "dependsOn"]);
  });
}

export function applyTemplate(id: string) {
  const template = TEMPLATES.find((t) => t.id === id);
  if (template) replaceText(template.text);
}

export function newEmpty() {
  replaceText(EMPTY);
}

export function fileName(): string {
  const group = (checkedOf(useBuilder.getState().text).value as { group?: unknown } | null)?.group;
  return `${typeof group === "string" && group ? group.replace(/[^\w.-]+/g, "-") : "jobs"}.yaml`;
}

export function download() {
  const blob = new Blob([useBuilder.getState().text], { type: "application/yaml" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = fileName();
  a.click();
  URL.revokeObjectURL(url);
}

export async function copyText() {
  try {
    await navigator.clipboard.writeText(useBuilder.getState().text);
    toast.success("YAML copied");
  } catch {
    toast.error("The browser did not allow copying");
  }
}

export function openFile() {
  const input = document.createElement("input");
  input.type = "file";
  input.accept = ".yaml,.yml,application/yaml,text/yaml";
  input.onchange = () => {
    const file = input.files?.[0];
    if (!file) return;
    void file.text().then((text) => {
      if (parse(text).errors.length) toast.warning(`${file.name} has YAML errors: fix them in the YAML pane`);
      replaceText(text);
      toast.success(`Opened ${file.name}`);
    });
  };
  input.click();
}

/** Shows a problem: its section (and job) in the forms, its place in the YAML. */
export function revealProblem(problem: Problem) {
  const s = useBuilder.getState();
  const job = jobIndexOf(problem.path);
  // the field may be on a step the editor is not showing: open that step
  if (job !== undefined) s.openJob(job, stepOfProblem(problem.path, taskTypeOf(jobsOf(checkedOf(s.text).value)[job] ?? {})));
  else if (problem.path.length > 0) s.setSection(sectionOf(problem.path));
  if (problem.range) s.revealRange(problem.range);
}
