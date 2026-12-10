import {
  CODECS,
  ENCRYPTIONS,
  EXTRACT_CODECS,
  HARDWARE,
  isObject,
  JOB_KINDS,
  type Json,
  kindOf,
  LADDER_PRESETS,
  SEGMENT_FORMATS,
  STRATEGIES,
  taskOf,
  taskTypeOf,
} from "./jobFile";
import type { JobStep } from "./steps";

/**
 * One line of a job's overview: what was picked, in a few words, and the step that changes it.
 * `unset` marks a value the job still needs (shown muted, as a prompt).
 */
export interface SummaryItem {
  step: JobStep;
  label: string;
  value: string;
  unset?: boolean;
}

const label = (choices: readonly { value: string; label: string }[], value: unknown, fallback: string) =>
  choices.find((c) => typeof value === "string" && c.value === value.trim().toLowerCase())?.label ?? (typeof value === "string" && value.trim() ? value : fallback);

const text = (v: unknown): string | null => (typeof v === "string" && v.trim() ? v.trim() : typeof v === "number" ? String(v) : null);

/** The last part of a path (`${in}/films/heat.mkv` → `heat.mkv`); the whole text when it has none. */
export function lastPart(path: string): string {
  const parts = path.replace(/\\/g, "/").replace(/\/+$/, "").split("/");
  return parts[parts.length - 1] || path;
}

function required(step: JobStep, name: string, value: unknown, short = false): SummaryItem {
  const t = text(value);
  return t ? { step, label: name, value: short ? lastPart(t) : t } : { step, label: name, value: "not set", unset: true };
}

function list(v: unknown): string | null {
  return Array.isArray(v) && v.length ? v.map(String).join(", ") : null;
}

function hlsItems(task: Json): SummaryItem[] {
  const video = task.video !== false;
  const audio = task.audio !== false;
  const subtitles = task.subtitles !== false;
  // counts, not track numbers: "video · 2 audio · all subtitles" reads at a glance
  const count = (v: unknown, kind: string) => {
    const tracks = isObject(v) && Array.isArray(v.tracks) ? v.tracks.length : null;
    if (tracks !== null) return `${tracks} ${kind}`;
    if (isObject(v) && list(v.languages)) return `${kind} (${list(v.languages)})`;
    return `all ${kind}`;
  };
  const videoTrack = isObject(task.video) ? text(task.video.track) : null;
  const content = [
    video && (videoTrack ? `video track ${videoTrack}` : "video"),
    audio && count(task.audio, "audio"),
    subtitles && count(task.subtitles, "subtitles"),
  ].filter(Boolean);
  const items: SummaryItem[] = [
    { step: "source", label: "Content", value: content.length ? content.join(" · ") : "nothing", unset: content.length === 0 },
    required("source", "Input", task.input, true),
    required("source", "Output", task.output),
  ];
  if (video) {
    const ladder = Array.isArray(task.ladder)
      ? task.ladder.map((r) => (isObject(r) ? String(r.name ?? "custom") : String(r))).join(", ")
      : label(LADDER_PRESETS, task.ladder ?? "standard", "Standard");
    const hardware = isObject(task.hardware) ? task.hardware.type : task.hardware;
    items.push({ step: "encoding", label: "Video", value: `${label(CODECS, task.codec ?? "h264", "H.264")} on ${label(HARDWARE, hardware ?? "cpu", "CPU")} · ${ladder}` });
  }
  if (audio) {
    const a = isObject(task.audio) ? task.audio : {};
    items.push({ step: "encoding", label: "Audio", value: `AAC ${text(a.bitrate) ?? "128"} kb/s · ${text(a.channels) === "6" ? "5.1" : `${text(a.channels) ?? "2"} channels`}` });
  }
  const encrypted = typeof task.encryption === "string" && task.encryption.trim().toLowerCase() === "aes-128";
  items.push({
    step: "packaging",
    label: "Segments",
    value: [
      `${label(SEGMENT_FORMATS, task.segmentFormat ?? "fmp4", "fMP4")} of ${text(task.segmentDuration) ?? "6s"}`,
      encrypted ? label(ENCRYPTIONS, "aes-128", "AES-128") : "clear",
      video && task.strategy ? label(STRATEGIES, task.strategy, "") : null,
    ]
      .filter(Boolean)
      .join(" · "),
  });
  return items;
}

function otherItems(type: string | undefined, task: Json): SummaryItem[] {
  switch (type) {
    case "hls-audio":
    case "hls-subtitles":
      return [
        required("settings", "Input", task.input, true),
        required("settings", "Package", task.output),
        { step: "settings", label: "Track", value: [text(task.language), text(task.name) && `as ${text(task.name)}`].filter(Boolean).join(" ") || "from the input" },
      ];
    case "extract":
      return [
        required("settings", "Input", task.input, true),
        required("settings", "Output", task.output),
        { step: "settings", label: "Stream", value: `${text(task.stream) ? `#${text(task.stream)}` : "not set"} · ${label(EXTRACT_CODECS, task.codec ?? "copy", "As it is")}`, unset: !text(task.stream) },
      ];
    case "thumbnails":
      return [
        required("settings", "Input", task.input, true),
        required("settings", "Output", task.output),
        { step: "settings", label: "Images", value: `every ${text(task.every) ?? "10s"} · ${text(task.width) ?? "320"} px wide` },
      ];
    case "ffmpeg": {
      const args = Array.isArray(task.args) ? task.args.length : 0;
      return [{ step: "settings", label: "Command", value: args ? `ffmpeg with ${args} arguments` : "no arguments", unset: args === 0 }];
    }
    default:
      return [];
  }
}

function runItem(job: Json): SummaryItem {
  const after = Array.isArray(job.dependsOn) ? job.dependsOn.map(String) : text(job.dependsOn) ? [text(job.dependsOn) as string] : [];
  const parts = [
    text(job.pool) ? `pool ${text(job.pool)}` : "default pool",
    after.length ? `after ${after.join(", ")}` : null,
    text(job.startAt) ? `starts ${text(job.startAt)}` : null,
    Array.isArray(job.after) && job.after.length ? `waits for ${job.after.length} other ${job.after.length === 1 ? "job" : "jobs"}` : null,
  ];
  return { step: "run", label: "Runs", value: parts.filter(Boolean).join(" · ") };
}

/** A job's overview, in the order of its steps. */
export function summarize(job: Json): SummaryItem[] {
  const kind = kindOf(job);
  const type = taskTypeOf(job);
  const task = taskOf(job);
  const id = text(job.id);
  return [
    { step: "task", label: "Job", value: JOB_KINDS.find((k) => k.value === kind)?.label ?? "no task type", unset: !kind },
    ...(id ? [{ step: "task" as const, label: "Id", value: id }] : []),
    ...(type === "hls" ? hlsItems(task) : otherItems(type, task)),
    runItem(job),
  ];
}
