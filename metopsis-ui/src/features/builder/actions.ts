import { toast } from "sonner";
import { jobsOf, newJob, taskOf, type TaskType } from "./model/jobFile";
import { jobIndexOf, type Problem, sectionOf } from "./model/problems";
import { EMPTY, TEMPLATES } from "./model/templates";
import { appendIn, deleteIn, moveItem, nodeAt, parse, setIn } from "./model/yamlDoc";
import { replaceText, undo, useBuilder } from "./store";
import { checkedOf } from "./useJobFile";

/** What the builder's buttons, menus and palette do: one place, outside the components. */

function jobIds(): string[] {
  return jobsOf(checkedOf(useBuilder.getState().text).value).map((j) => (typeof j.id === "string" ? j.id : ""));
}

export function addJob(type: TaskType) {
  const job = newJob(type, jobIds());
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

/** Changes the type of a job's task: what the new type cannot use is dropped. */
export function setTaskType(i: number, type: TaskType) {
  const fresh = newJob(type, []).task as Record<string, unknown>;
  useBuilder.getState().edit((doc) => {
    const task = (doc.toJS() as { jobs?: { task?: Record<string, unknown> }[] }).jobs?.[i]?.task ?? {};
    const keep = type === "ffmpeg" ? [] : ["input", "output"];
    const next: Record<string, unknown> = { ...fresh };
    for (const key of keep) if (typeof task[key] === "string") next[key] = task[key];
    setIn(doc, ["jobs", i, "task"], next);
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
  if (job !== undefined) s.openJob(job);
  else if (problem.path.length > 0) s.setSection(sectionOf(problem.path));
  if (problem.range) s.revealRange(problem.range);
}
