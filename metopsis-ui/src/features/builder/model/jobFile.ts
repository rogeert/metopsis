/**
 * What the forms know about a job file (`metopsis/v1`, kind `JobBatch`): the choices of each key,
 * with the words a user needs to pick one. The server's JSON Schema stays the authority (the YAML
 * pane lints with it, the dry run validates); this is its vocabulary for people.
 */

export type TaskType = "hls" | "thumbnails" | "ffmpeg";

export interface Choice<T extends string = string> {
  value: T;
  label: string;
  description?: string;
}

export const TASK_TYPES: readonly Choice<TaskType>[] = [
  { value: "hls", label: "HLS stream", description: "Probe a video, encode an adaptive ladder, write HLS with audio and subtitle tracks" },
  { value: "thumbnails", label: "Thumbnails", description: "One image every few seconds, for seek previews" },
  { value: "ffmpeg", label: "FFmpeg command", description: "Any ffmpeg arguments, run and monitored as a job" },
];

export const LADDER_PRESETS: readonly Choice[] = [
  { value: "standard", label: "Standard", description: "1080p, 720p, 480p, 360p" },
  { value: "uhd", label: "UHD", description: "2160p down to 360p" },
];

/** The rungs, largest first; a rung bigger than the source is dropped (never upscaled). */
export const RUNGS = ["2160p", "1440p", "1080p", "720p", "480p", "360p"] as const;

export const CODECS: readonly Choice[] = [
  { value: "h264", label: "H.264", description: "Plays everywhere: browsers, phones, TVs" },
  { value: "hevc", label: "HEVC", description: "About 40% smaller at the same quality; Safari, Apple devices, recent TVs" },
  { value: "av1", label: "AV1", description: "Smallest; recent browsers and hardware only" },
];

export const HARDWARE: readonly Choice[] = [
  { value: "cpu", label: "CPU", description: "Software encoders (x264, x265, SVT-AV1): best quality per bit, slowest" },
  { value: "nvenc", label: "NVIDIA", description: "NVENC, frames stay on the GPU. Needs an nvenc pool on the server" },
  { value: "vaapi", label: "VA-API", description: "Intel and AMD GPUs on Linux" },
  { value: "qsv", label: "Quick Sync", description: "Intel Quick Sync" },
  { value: "videotoolbox", label: "VideoToolbox", description: "macOS hardware encoders" },
];

export const SPEEDS: readonly Choice[] = [
  { value: "fast", label: "Fast" },
  { value: "balanced", label: "Balanced" },
  { value: "quality", label: "Quality" },
];

export const STRATEGIES: readonly Choice[] = [
  { value: "single-pass", label: "Single pass", description: "Decode once, encode every rendition in one FFmpeg process" },
  { value: "per-rendition", label: "Per rendition", description: "One process per rendition, run in parallel by the pools" },
];

export const SEGMENT_FORMATS: readonly Choice[] = [
  { value: "fmp4", label: "fMP4", description: "Fragmented MP4 (CMAF): every codec, modern players" },
  { value: "mpeg-ts", label: "MPEG-TS", description: "Old players only; H.264 only" },
];

/** Common audio languages (ISO 639-2), offered as one-click additions. */
export const LANGUAGES = ["ita", "eng", "fra", "deu", "spa", "por", "jpn"] as const;

/**
 * `${name}` references (the name is trimmed); `${env:NAME}` reads the server's environment and
 * `$${` is a literal `${`. The same pattern as the server's Interpolator.
 */
export const VAR_REF = /\$\$\{|\$\{([^}]*)\}/g;

export const ID_PATTERN = /^[A-Za-z0-9][A-Za-z0-9_.-]*$/;

const ISO_DURATION = /^p(?=.)(\d+d)?(t(?=.)(\d+h)?(\d+m)?(\d+([.,]\d{0,9})?s)?)?$/;
const DURATION_PARTS = /^(\d+(\.\d+)?(ms|s|m|h|d))+$/;

/**
 * Whether text reads as a duration the way the server's Durations.parse reads it: trimmed and
 * case-insensitive; 6s, 1h30m, 500ms, bare seconds, or ISO-8601 (PT6S).
 */
export function isDuration(text: string): boolean {
  const t = text.trim().toLowerCase();
  if (t.startsWith("p")) return ISO_DURATION.test(t) && t !== "pt";
  return /^\d+(\.\d+)?$/.test(t) || DURATION_PARTS.test(t);
}

/**
 * Whether an enum value names a constant the way the server's Obj.enumValue matches it: trimmed,
 * case-insensitive, `-` read as `_`, or one of the aliases.
 */
export function enumIs(value: unknown, constant: string, aliases: readonly string[] = []): boolean {
  if (typeof value !== "string") return false;
  const norm = (s: string) => s.trim().toUpperCase().replace(/-/g, "_");
  return norm(value) === norm(constant) || aliases.includes(value.trim().toLowerCase());
}

// ---- reading a parsed job file (loosely: the text may be half written) -------------------------

export type Json = Record<string, unknown>;

export function isObject(v: unknown): v is Json {
  return typeof v === "object" && v !== null && !Array.isArray(v);
}

export function jobsOf(value: unknown): Json[] {
  const jobs = isObject(value) ? value.jobs : undefined;
  return Array.isArray(jobs) ? jobs.map((j) => (isObject(j) ? j : {})) : [];
}

export function taskOf(job: Json): Json {
  return isObject(job.task) ? job.task : {};
}

export function taskTypeOf(job: Json): TaskType | undefined {
  const t = taskOf(job).type;
  return t === "hls" || t === "thumbnails" || t === "ffmpeg" ? t : undefined;
}

export function getIn(value: unknown, path: readonly (string | number)[]): unknown {
  let cur = value;
  for (const seg of path) {
    if (Array.isArray(cur)) cur = cur[Number(seg)];
    else if (isObject(cur)) cur = cur[String(seg)];
    else return undefined;
  }
  return cur;
}

/** A new job of a type, with an id not yet taken. */
export function newJob(type: TaskType, taken: readonly string[]): Json {
  const base = type === "hls" ? "stream" : type === "thumbnails" ? "thumbs" : "command";
  let id = base;
  for (let n = 2; taken.includes(id); n++) id = `${base}-${n}`;
  const task: Json =
    type === "hls"
      ? { type, input: "${in}/movie.mkv", output: "${out}/" + id, ladder: "standard" }
      : type === "thumbnails"
        ? { type, input: "${in}/movie.mkv", output: "${out}/" + id, every: "10s", width: 320 }
        : { type, args: ["-i", "${in}/movie.mkv", "-c", "copy", "-y", "${out}/copy.mkv"] };
  return { id, task };
}
