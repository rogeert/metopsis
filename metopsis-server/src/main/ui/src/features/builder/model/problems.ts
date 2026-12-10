import {
  ancestorsOf,
  enumIs,
  folderKey,
  FOLDER_NAME,
  ID_PATTERN,
  isDuration,
  isObject,
  type Json,
  jobsOf,
  LANGUAGE_CODE,
  RUNGS,
  TASK_TYPES,
  taskOf,
  type TaskType,
  taskTypeOf,
  TRACK_TYPES,
  VAR_REF,
} from "./jobFile";
import { parse, type Path, rangeAt } from "./yamlDoc";

/**
 * The problems of a job file found in the browser, as the user types: enough to point at the
 * field and section to fix. The server's dry run is the real check (it also probes the inputs);
 * this catches what can be known from the text alone, reading values the way the server's parser
 * does (case, aliases, duration grammar) so it never blocks a file the server would take.
 */

export type Section = "file" | "defaults" | "jobs" | "review";

export interface Problem {
  severity: "error" | "warning";
  message: string;
  path: Path;
  /** Where it is in the text, for the YAML pane. */
  range?: [number, number];
}

export interface Checked {
  /** The parsed file, or null when the YAML cannot be read. */
  value: unknown;
  problems: Problem[];
}

export function sectionOf(path: Path): Section {
  if (path[0] === "jobs") return "jobs";
  if (path[0] === "defaults") return "defaults";
  return "file";
}

/** The index of the job a problem belongs to, if any. */
export function jobIndexOf(path: Path): number | undefined {
  return path[0] === "jobs" && typeof path[1] === "number" ? path[1] : undefined;
}

/**
 * @param provided variable names given at submit time (`?var=`): a `${name}` they define is not
 *     reported
 */
export function check(text: string, provided: readonly string[] = []): Checked {
  if (!text.trim()) {
    return { value: null, problems: [{ severity: "error", message: "The file is empty: start from a template", path: [] }] };
  }
  const doc = parse(text);
  if (doc.errors.length) {
    return {
      value: null,
      problems: doc.errors.map((e) => ({
        severity: "error" as const,
        message: e.message.split("\n")[0],
        path: [],
        range: [e.pos[0], e.pos[1]] as [number, number],
      })),
    };
  }
  const value: unknown = doc.toJS({ maxAliasCount: 100 });
  const problems: Problem[] = [];
  const add = (severity: Problem["severity"], message: string, path: Path) =>
    problems.push({ severity, message, path, range: rangeAt(doc, path) });

  if (!isObject(value)) {
    add("error", "A job file is a map with apiVersion, kind and jobs", []);
    return { value, problems };
  }
  if (value.apiVersion !== "metopsis/v1") add("error", "apiVersion must be metopsis/v1", ["apiVersion"]);
  if (value.kind !== "JobBatch") add("error", "kind must be JobBatch", ["kind"]);

  const defaults = isObject(value.defaults) ? value.defaults : {};
  checkDurations(defaults, ["defaults"], add);
  checkRun(defaults, ["defaults"], add);

  const jobs = jobsOf(value);
  if (jobs.length === 0) add("error", "Add at least one job", ["jobs"]);
  const ids = jobs.map((j) => (typeof j.id === "string" ? j.id : ""));
  jobs.forEach((job, i) => checkJob(job, i, ids, add));
  checkCycles(jobs, ids, add);
  checkTrackJobs(jobs, ids, add);
  checkVariables(value, provided, add);
  return { value, problems };
}

type Add = (severity: Problem["severity"], message: string, path: Path) => void;

/**
 * `${name}` must be defined in vars or given when submitting. The server resolves them in group,
 * defaults and jobs (vars themselves see only the environment) and refuses an undefined one; here
 * it is a warning, since the review step can still give it.
 */
function checkVariables(value: Json, provided: readonly string[], add: Add) {
  const defined = new Set([...(isObject(value.vars) ? Object.keys(value.vars) : []), ...provided.map((p) => p.trim())]);
  const used = new Set<string>();
  JSON.stringify([value.group ?? null, value.defaults ?? null, value.jobs ?? null]).replace(VAR_REF, (match, name?: string) => {
    if (name !== undefined && !name.trim().startsWith("env:")) used.add(name.trim());
    return match;
  });
  for (const name of used) {
    if (!defined.has(name)) add("warning", `\${${name}} is not in vars: set it there or when submitting`, ["vars"]);
  }
}

function checkDurations(where: Json, path: Path, add: Add) {
  for (const key of ["timeout", "segmentDuration", "every", "mediaDuration"]) {
    const v = where[key];
    // a variable is resolved before the value is read: its value is the server's to check
    if (typeof v === "string" && !v.includes("${") && !isDuration(v)) {
      add("error", `${key}: "${v}" is not a duration (6s, 1h30m, 500ms)`, [...path, key]);
    }
  }
}

/** Keys the server reads as whole numbers: text (even a `${variable}`) is refused there. */
function checkInteger(where: Json, key: string, path: Path, add: Add) {
  const v = where[key];
  if (v !== undefined && v !== null && !Number.isInteger(v)) {
    add("error", `${key} must be a whole number, not "${String(v)}"`, [...path, key]);
  }
}

/** An ISO date and time, with or without an offset, as the server reads `startAt` (`OffsetDateTime`, `LocalDateTime`). */
const START_AT = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d{1,9})?)?(Z|[+-]\d{2}:\d{2}(:\d{2})?)?$/;

/** priority, retry, startAt and after: the same for the defaults and for a job. */
function checkRun(where: Json, path: Path, add: Add) {
  checkInteger(where, "priority", path, add);
  if (where.startAt != null && !(typeof where.startAt === "string" && START_AT.test(where.startAt.trim()))) {
    add("error", `startAt: "${String(where.startAt)}" is not a date and time such as 2026-12-08T02:00`, [...path, "startAt"]);
  }
  if (where.after != null) {
    if (!Array.isArray(where.after)) add("error", "after: a list of { group, job } or job ids", [...path, "after"]);
    else
      where.after.forEach((e, i) => {
        const ok = typeof e === "string" || (isObject(e) && typeof e.group === "string" && typeof e.job === "string");
        if (!ok) add("error", "after: { group: <batch>, job: <id in its file> } or a job id", [...path, "after", i]);
      });
  }
  if (isObject(where.retry)) {
    checkInteger(where.retry, "attempts", [...path, "retry"], add);
    checkDurations(where.retry, [...path, "retry"], add);
  } else {
    checkInteger(where, "retry", path, add);
  }
}

/**
 * The keys each task type takes, as the server's parser allows them (`Obj.allowOnly`): it refuses
 * any other, so a key left over from another type is an error here too.
 */
export const TASK_KEYS: Record<TaskType, readonly string[]> = {
  ffmpeg: ["type", "args", "createDirectories", "mediaDuration"],
  hls: ["type", "input", "output", "video", "ladder", "codec", "hardware", "strategy", "segmentDuration", "segmentFormat", "audio", "subtitles", "encryption"],
  "hls-audio": ["type", "input", "output", "track", "languages", "language", "name", "title", "default", "replace", "bitrate", "channels", "sampleRate", "segmentDuration", "segmentFormat"],
  "hls-subtitles": ["type", "input", "output", "track", "languages", "language", "name", "title", "default", "forced", "replace"],
  extract: ["type", "input", "output", "stream", "codec", "bitrate"],
  thumbnails: ["type", "input", "output", "every", "width"],
};

/** dependsOn: a list, or one id on its own (`dependsOn: stream`). */
function dependenciesOf(job: Json): { id: string; at: Path }[] {
  const d = job.dependsOn;
  if (Array.isArray(d)) return d.map((x, k) => ({ id: String(x), at: ["dependsOn", k] }));
  if (typeof d === "string" || typeof d === "number") return [{ id: String(d), at: ["dependsOn"] }];
  return [];
}

function checkJob(job: Json, i: number, ids: string[], add: Add) {
  const at = (...rest: (string | number)[]) => ["jobs", i, ...rest];
  const id = ids[i];
  if (!id) add("error", `Job ${i + 1} has no id`, at("id"));
  else if (!ID_PATTERN.test(id)) add("error", `Id "${id}": letters, digits, - _ . only`, at("id"));
  else if (ids.indexOf(id) !== i) add("error", `Id "${id}" is used twice`, at("id"));
  checkDurations(job, at(), add);
  checkRun(job, at(), add);

  for (const dep of dependenciesOf(job)) {
    if (dep.id === id) add("error", `${id} cannot depend on itself`, at(...dep.at));
    else if (!ids.includes(dep.id)) add("error", `dependsOn: no job "${dep.id}"`, at(...dep.at));
  }

  const task = taskOf(job);
  const type = taskTypeOf(job);
  if (!isObject(job.task)) {
    add("error", `${id || `Job ${i + 1}`} has no task`, at("task"));
    return;
  }
  if (!type) {
    add("error", `Unknown task type "${String(task.type ?? "")}": ${TASK_TYPES.map((t) => t.value).join(", ")}`, at("task", "type"));
    return;
  }
  for (const key of Object.keys(task)) {
    if (!TASK_KEYS[type].includes(key)) add("error", `${key}: not a key of a ${type} task`, at("task", key));
  }
  checkDurations(task, at("task"), add);
  if (type === "ffmpeg") {
    if (!Array.isArray(task.args) || task.args.length === 0) add("error", "An ffmpeg task needs its arguments", at("task", "args"));
    return;
  }
  for (const key of ["input", "output"]) {
    if (typeof task[key] !== "string" || !task[key]) add("error", `${type} task: ${key} is required`, at("task", key));
  }
  if (type === "thumbnails") checkInteger(task, "width", at("task"), add);
  if (type === "extract") checkExtract(task, at("task"), add);
  if (type === "hls") checkHls(task, at("task"), add);
  if (TRACK_TYPES.includes(type)) checkTracks(task, type, at("task"), add);
}

/** extract: the stream by index, and a bitrate only when re-encoding (as the server's parser reads them). */
function checkExtract(task: Json, path: Path, add: Add) {
  if (task.stream == null) add("error", "stream is required: the stream's index, as the Sources page or metopsis probe lists it", [...path, "stream"]);
  else if (!Number.isInteger(task.stream) || (task.stream as number) < 0 || (task.stream as number) > 9999) {
    add("error", `stream must be a whole number from 0 to 9999, not "${String(task.stream)}"`, [...path, "stream"]);
  }
  const aac = task.codec != null && enumIs(task.codec, "AAC", []);
  if (task.codec != null && !aac && !enumIs(task.codec, "COPY", [])) add("error", `codec: "${String(task.codec)}" is copy or aac`, [...path, "codec"]);
  checkInteger(task, "bitrate", path, add);
  if (task.bitrate != null && !aac) add("error", "bitrate needs codec: aac (a copy keeps the source's bitrate)", [...path, "bitrate"]);
}

/** hls-audio and hls-subtitles: which tracks, and how they show in the player. */
function checkTracks(task: Json, type: TaskType, path: Path, add: Add) {
  checkInteger(task, "track", path, add);
  if (Number.isInteger(task.track) && ((task.track as number) < 1 || (task.track as number) > 99)) {
    add("error", "track counts from 1: the first track of its kind is 1", [...path, "track"]);
  }
  const languages = Array.isArray(task.languages) ? task.languages : task.languages === undefined || task.languages === null ? [] : [task.languages];
  if (task.track !== undefined && task.track !== null && languages.length > 0) {
    add("error", "Choose tracks by position (track) or by language (languages), not both", [...path, "languages"]);
  }
  if (typeof task.language === "string" && !task.language.includes("${") && !LANGUAGE_CODE.test(task.language)) {
    add("error", `language: "${task.language}" is not an ISO 639 code (ita, it, eng)`, [...path, "language"]);
  }
  if (typeof task.name === "string" && !task.name.includes("${") && !FOLDER_NAME.test(task.name)) {
    add("error", `name: "${task.name}" is a folder name: letters, digits, - and _ only`, [...path, "name"]);
  }
  if (typeof task.title === "string" && task.title.includes('"')) {
    add("error", 'title cannot contain " (it is quoted in the playlist)', [...path, "title"]);
  }
  if (type === "hls-audio") {
    for (const key of ["bitrate", "channels", "sampleRate"]) checkInteger(task, key, path, add);
  }
}

function checkHls(task: Json, path: Path, add: Add) {
  const ladder = task.ladder;
  if (Array.isArray(ladder)) {
    if (ladder.length === 0) add("error", "The ladder has no rung", [...path, "ladder"]);
    ladder.forEach((r, k) => {
      if (typeof r === "string" && !(RUNGS as readonly string[]).includes(r.toLowerCase())) {
        add("error", `Unknown rung "${r}": ${RUNGS.join(", ")}`, [...path, "ladder", k]);
      }
    });
  }
  const video = task.video !== false;
  if (!video && task.audio === false) {
    add("error", "A package needs video or audio. To add subtitles to an existing package, use an Add subtitles job", [...path, "video"]);
  }
  if (!video) {
    for (const key of ["ladder", "codec", "hardware"]) {
      // `!= null`: the server reads a null value as absent
      if (task[key] != null) add("error", `${key} has no effect without video: remove it`, [...path, key]);
    }
  }
  const mpegTs = enumIs(task.segmentFormat, "MPEG_TS", ["ts"]);
  const h264 = task.codec === undefined || enumIs(task.codec, "H264", ["avc"]);
  if (video && mpegTs && !h264) add("error", "MPEG-TS segments carry H.264 only: use fMP4 for HEVC or AV1", [...path, "segmentFormat"]);
  if (isObject(task.audio)) {
    for (const key of ["bitrate", "channels", "sampleRate"]) checkInteger(task.audio, key, [...path, "audio"], add);
    if (Array.isArray(task.audio.tracks) && task.audio.tracks.length > 0 && task.audio.languages != null) {
      add("error", "Choose audio by track or by language, not both", [...path, "audio", "tracks"]);
    }
  }
  if (isObject(task.hardware) && ["nvenc", "cuda"].includes(String(task.hardware.type).toLowerCase())) {
    checkInteger(task.hardware, "device", [...path, "hardware"], add);
  }
}

/**
 * Track jobs add to a package: two of them adding the same named track to one package would
 * write the same folder at once, and one that does not wait for the job writing its package would
 * find no master to update (the server refuses both). The folders of unnamed tracks come from the
 * inputs' languages, which only the dry run knows.
 */
function checkTrackJobs(jobs: Json[], ids: string[], add: Add) {
  const named = new Map<string, string>();
  const writers = new Map<string, string>();
  jobs.forEach((job, i) => {
    const output = folderKey(taskOf(job).output);
    if (taskTypeOf(job) === "hls" && output && ids[i]) writers.set(output, ids[i]);
  });
  jobs.forEach((job, i) => {
    const type = taskTypeOf(job);
    const task = taskOf(job);
    const output = folderKey(task.output);
    if (!type || !TRACK_TYPES.includes(type) || !output) return;
    if (typeof task.name === "string" && task.name) {
      const folder = `${type === "hls-audio" ? "audio" : "sub"}/${task.name}`;
      // folder names compare ignoring case, as on the server: audio/IT and audio/it are one folder on Windows and macOS
      const key = `${output}\u0000${folder.toLowerCase()}`;
      const first = named.get(key);
      if (first !== undefined) {
        add("error", `${folder} is also added by job '${first}': give one of them another name`, ["jobs", i, "task", "name"]);
      } else {
        named.set(key, ids[i] || `job ${i + 1}`);
      }
    }
    const writer = writers.get(output);
    if (writer && writer !== ids[i] && !ancestorsOf(jobs, i).has(writer)) {
      add("error", `'${writer}' writes the package this job adds to: add it to Runs after, so the tracks are added once it is written`, ["jobs", i, "dependsOn"]);
    }
  });
}

function checkCycles(jobs: Json[], ids: string[], add: Add) {
  const deps = new Map(ids.map((id, i) => [id, dependenciesOf(jobs[i]).map((d) => d.id)]));
  const state = new Map<string, "visiting" | "done">();
  const visit = (id: string, trail: string[]): string[] | null => {
    if (state.get(id) === "done") return null;
    if (state.get(id) === "visiting") return [...trail.slice(trail.indexOf(id)), id];
    state.set(id, "visiting");
    for (const d of deps.get(id) ?? []) {
      if (!deps.has(d)) continue;
      const cycle = visit(d, [...trail, id]);
      if (cycle) return cycle;
    }
    state.set(id, "done");
    return null;
  };
  for (const id of ids) {
    const cycle = id ? visit(id, []) : null;
    if (cycle) {
      add("error", `Dependency cycle: ${cycle.join(" → ")}`, ["jobs", ids.indexOf(cycle[0]), "dependsOn"]);
      return;
    }
  }
}
