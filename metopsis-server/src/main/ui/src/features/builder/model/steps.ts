import type { Path } from "./yamlDoc";
import type { TaskType } from "./jobFile";

/**
 * The job editor shows one step at a time: what the job is, where it reads and writes, how it
 * encodes, how it packages, and how it runs. An HLS job has all five; the other task types have
 * their task's fields in one "Settings" step.
 */
export type JobStep = "task" | "source" | "encoding" | "packaging" | "settings" | "run";

export interface StepInfo {
  id: JobStep;
  label: string;
  description: string;
}

const TASK: StepInfo = { id: "task", label: "Task", description: "What the job does, and what it is called" };
const RUN: StepInfo = { id: "run", label: "Run", description: "Pool, priority, retries, a start time and the jobs it waits for" };

const HLS: readonly StepInfo[] = [
  TASK,
  { id: "source", label: "Source", description: "What goes into the package, the input and the output folder" },
  { id: "encoding", label: "Encoding", description: "The video ladder, codec and hardware, and the audio" },
  { id: "packaging", label: "Packaging", description: "Segments, encryption and how the encodes are split" },
  RUN,
];

const OTHER: readonly StepInfo[] = [TASK, { id: "settings", label: "Settings", description: "The task's input, output and options" }, RUN];

export function stepsFor(type: TaskType | undefined): readonly StepInfo[] {
  return type === "hls" ? HLS : OTHER;
}

/** Keys of a job (outside its task) that belong to the Task step; every other one is Run's. */
const JOB_TASK_KEYS = new Set(["id", "name"]);
const HLS_SOURCE = new Set(["input", "output", "video", "subtitles"]);
const HLS_ENCODING = new Set(["ladder", "codec", "hardware"]);
const HLS_PACKAGING = new Set(["segmentDuration", "segmentFormat", "encryption", "strategy"]);
/** Under `audio`: the tracks are what goes in (Source), the rest is how it is encoded. */
const AUDIO_SOURCE = new Set(["tracks"]);

/**
 * The step showing a field, from its path inside the job (`["task", "ladder"]`, `["pool"]`). A
 * path the editor does not know lands on the step of its nearest known part.
 */
export function stepOf(inJob: Path, type: TaskType | undefined): JobStep {
  const [first, second, third] = inJob;
  if (first === undefined || (typeof first === "string" && JOB_TASK_KEYS.has(first))) return "task";
  if (first !== "task") return "run";
  if (second === undefined || second === "type") return "task";
  if (type !== "hls") return "settings";
  if (typeof second !== "string") return "source";
  if (HLS_SOURCE.has(second)) return "source";
  if (HLS_ENCODING.has(second)) return "encoding";
  if (HLS_PACKAGING.has(second)) return "packaging";
  if (second === "audio") return third === undefined || (typeof third === "string" && AUDIO_SOURCE.has(third)) ? "source" : "encoding";
  return "source";
}

/** The step of a problem's path in the file, when it is inside job `index`. */
export function stepOfProblem(path: Path, type: TaskType | undefined): JobStep {
  return stepOf(path.slice(2), type);
}

/** Where to go next or back; null at the ends. */
export function neighbour(steps: readonly StepInfo[], current: JobStep, by: 1 | -1): JobStep | null {
  const i = steps.findIndex((s) => s.id === current);
  const next = steps[(i < 0 ? 0 : i) + by];
  return next ? next.id : null;
}
