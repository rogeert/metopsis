/**
 * What the forms know about a job file (`metopsis/v1`, kind `JobBatch`): the choices of each key,
 * with the words a user needs to pick one. The server's JSON Schema stays the authority (the YAML
 * pane lints with it, the dry run validates); this is its vocabulary for people.
 */

export type TaskType = "hls" | "hls-audio" | "hls-subtitles" | "extract" | "thumbnails" | "ffmpeg";

/** The task types that add tracks to a package another job (or an earlier run) wrote. */
export const TRACK_TYPES: readonly TaskType[] = ["hls-audio", "hls-subtitles"];

export interface Choice<T extends string = string> {
  value: T;
  label: string;
  description?: string;
}

export const TASK_TYPES: readonly Choice<TaskType>[] = [
  { value: "hls", label: "HLS package", description: "A new stream: video ladder, audio and subtitles, or audio only" },
  { value: "hls-audio", label: "Add audio", description: "A dub or commentary from another file, added to an existing package" },
  { value: "hls-subtitles", label: "Add subtitles", description: "An .srt or .ass file (or a file's text subtitles) added to a package" },
  { value: "extract", label: "Extract a stream", description: "One audio, subtitle or video stream to a file of its own" },
  { value: "thumbnails", label: "Thumbnails", description: "One image every few seconds, for seek previews" },
  { value: "ffmpeg", label: "FFmpeg command", description: "Any ffmpeg arguments, run and monitored as a job" },
];

/**
 * What "Add job" offers: the task types, plus an audio-only package (an `hls` task with
 * `video: false`), which people look for by that name.
 */
export type JobKind = TaskType | "hls-audio-only";

export interface JobKindChoice extends Choice<JobKind> {
  group: "Create" | "Add to a package" | "Other";
}

export const JOB_KINDS: readonly JobKindChoice[] = [
  { value: "hls", group: "Create", label: "Video stream (HLS)", description: "Adaptive video ladder with every audio language and subtitles" },
  { value: "hls-audio-only", group: "Create", label: "Audio-only stream (HLS)", description: "A podcast, a soundtrack, a radio show: audio renditions, no video" },
  { value: "hls-audio", group: "Add to a package", label: "Add an audio track", description: "A dub or commentary from a separate file, into an existing package" },
  { value: "hls-subtitles", group: "Add to a package", label: "Add subtitles", description: "An .srt or .ass file, as WebVTT, into an existing package" },
  { value: "extract", group: "Other", label: "Extract a stream", description: "One audio track, subtitle or the video to a file: .mka, .srt, .sup ..." },
  { value: "thumbnails", group: "Other", label: "Thumbnails", description: "One image every few seconds, for seek previews" },
  { value: "ffmpeg", group: "Other", label: "FFmpeg command", description: "Any ffmpeg arguments, run and monitored as a job" },
];

/** Which tracks of the input a track job takes. */
export const TRACK_SELECTIONS: readonly Choice[] = [
  { value: "all", label: "All", description: "Every track of the input (the usual case: a dub file has one)" },
  { value: "languages", label: "By language", description: "The tracks in these languages, in the input's order" },
  { value: "track", label: "By position", description: "One track: the first, second, ... of its kind in the input" },
];

/** ISO 639 codes the server takes for `language`: two or three letters. */
export const LANGUAGE_CODE = /^[A-Za-z]{2,3}$/;
/** How an `extract` task writes its stream (`StreamExtraction.Codec`). */
export const EXTRACT_CODECS: readonly Choice[] = [
  { value: "copy", label: "As it is", description: "Copied; text subtitles take the output's format (.srt, .vtt, .ass)" },
  { value: "aac", label: "AAC", description: "Audio re-encoded, for players that cannot play DTS or TrueHD" },
];

/** A track's folder name (`name`). */
export const FOLDER_NAME = /^[A-Za-z0-9_-]+$/;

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

/** `encryption` of an hls task: the server needs a key store (`metopsis.server.playback.key-store`). */
export const ENCRYPTIONS: readonly Choice[] = [
  { value: "none", label: "None", description: "Segments in the clear" },
  { value: "aes-128", label: "AES-128", description: "Segments encrypted; players fetch the key from nginx with a signed link" },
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
  return TASK_TYPES.some((c) => c.value === t) ? (t as TaskType) : undefined;
}

/** What a job makes, in a word, for lists and graph nodes: an `hls` task without video is audio only. */
export function kindOf(job: Json): JobKind | undefined {
  const type = taskTypeOf(job);
  return type === "hls" && taskOf(job).video === false ? "hls-audio-only" : type;
}

/** The ids a job waits for: `dependsOn` is a list, or one id on its own. */
export function dependsOnOf(job: Json): string[] {
  const d = job.dependsOn;
  if (Array.isArray(d)) return d.map(String);
  if (typeof d === "string" || typeof d === "number") return [String(d)];
  return [];
}

/** The ids a job runs after: its dependsOn, and theirs, and so on (unknown ids end the chain). */
export function ancestorsOf(jobs: readonly Json[], index: number): Set<string> {
  const ids = jobs.map((j) => (typeof j.id === "string" ? j.id : ""));
  const seen = new Set<string>();
  const stack = dependsOnOf(jobs[index] ?? {});
  while (stack.length) {
    const id = stack.pop()!;
    if (seen.has(id)) continue;
    seen.add(id);
    const k = ids.indexOf(id);
    if (k >= 0) stack.push(...dependsOnOf(jobs[k]));
  }
  return seen;
}

/** The output folder as written, without a trailing slash: two spellings of one folder compare equal. */
export function folderKey(output: unknown): string | undefined {
  return typeof output === "string" && output.trim() ? output.trim().replace(/[\\/]+$/, "") : undefined;
}

/** The packages the `hls` jobs of the file write: where a track job can add to. */
export function packagesOf(value: unknown): { id: string; output: string; index: number }[] {
  return jobsOf(value).flatMap((job, index) => {
    const output = taskOf(job).output;
    return taskTypeOf(job) === "hls" && typeof job.id === "string" && job.id && typeof output === "string" && output
      ? [{ id: job.id, output, index }]
      : [];
  });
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

const BASE_IDS: Record<JobKind, string> = {
  hls: "stream",
  "hls-audio-only": "audio",
  "hls-audio": "dub",
  "hls-subtitles": "subtitles",
  extract: "extract",
  thumbnails: "thumbs",
  ffmpeg: "command",
};

/**
 * A new job of a kind, with an id not yet taken. A track job is pointed at the last package of the
 * file and runs after the job that writes it: the master it updates must exist by then.
 */
export function newJob(kind: JobKind, taken: readonly string[], packages: readonly { id: string; output: string }[] = []): Json {
  const base = BASE_IDS[kind];
  let id = base;
  for (let n = 2; taken.includes(id); n++) id = `${base}-${n}`;
  const pkg = packages.at(-1);
  switch (kind) {
    case "hls":
      return { id, task: { type: kind, input: "${in}/movie.mkv", output: "${out}/" + id, ladder: "standard" } };
    case "hls-audio-only":
      return { id, task: { type: "hls", input: "${in}/episode.flac", output: "${out}/" + id, video: false, subtitles: false } };
    case "hls-audio":
    case "hls-subtitles": {
      const task: Json = {
        type: kind,
        input: kind === "hls-audio" ? "${in}/dub.m4a" : "${in}/movie.it.srt",
        output: pkg?.output ?? "${out}/stream",
      };
      return pkg ? { id, dependsOn: [pkg.id], task } : { id, task };
    }
    case "extract":
      return { id, task: { type: kind, input: "${in}/movie.mkv", output: "${out}/movie.it.mka", stream: 1 } };
    case "thumbnails":
      return { id, task: { type: kind, input: "${in}/movie.mkv", output: "${out}/" + id, every: "10s", width: 320 } };
    case "ffmpeg":
      return { id, task: { type: kind, args: ["-i", "${in}/movie.mkv", "-c", "copy", "-y", "${out}/copy.mkv"] } };
  }
}
