import { Document } from "yaml";
import type { SourceView, StreamView, TitleView } from "@/api/types";

/**
 * What the Sources page makes of a source: the package (its video, audio and subtitle tracks,
 * picked), and files extracted from single streams.
 *
 * The package is made either as **one job** (an `hls` job taking the picked tracks:
 * `video: { track }`, `audio: { tracks }`, `subtitles: { tracks }`; the source is decoded once) or
 * as **one job per track**: an `hls` job for the video (or the first audio track of an
 * audio-only package), then an `hls-audio` / `hls-subtitles` job per other track (`track:` its
 * position), named apart from the package's other tracks and waiting for the package job. Adding
 * to a package that already exists is always one job per track. Each file is an `extract` job
 * (`stream:` its index) writing next to the package.
 *
 * Pure, so the batch a selection produces is unit-tested; the server checks it again when it is
 * submitted (or dry-run in the builder).
 */

/** How the package is made: one `hls` job, or a job per track. */
export type PackageMode = "one" | "tracks";

/** The package: which track of each kind goes in (stream indexes), and how it is made. */
export interface PackageChoice {
  enabled: boolean;
  mode: PackageMode;
  video: number | null;
  audio: number[];
  subtitles: number[];
}

/** What to make of a source: the package, and a {@link FileOption} id per stream to extract. */
export interface Selection {
  package: PackageChoice;
  files: Record<number, string | null>;
}

/** Packaging off, with everything that can go in picked for when it is turned on. */
export function defaultSelection(source: SourceView): Selection {
  const video = source.streams.find((s) => s.kind === "VIDEO" && s.packageable);
  return {
    package: {
      enabled: false,
      mode: "one",
      video: video?.index ?? null,
      audio: source.streams.filter((s) => s.kind === "AUDIO").map((s) => s.index),
      subtitles: source.streams.filter((s) => s.kind === "SUBTITLE" && s.packageable).map((s) => s.index),
    },
    files: {},
  };
}

export interface FileOption {
  id: string;
  label: string;
  ext: string;
  /** Re-encode audio; unset copies. */
  codec?: "aac";
}

/** Where the outputs of the title go. */
export interface Destination {
  /** The title's folder: extracted files go here. */
  folder: string;
  /** The HLS package's folder. */
  packageFolder: string;
  /** Base name of extracted files. */
  fileName: string;
  packageExists: boolean;
  /** Track folders the package already has (`audio/it`). */
  tracks: string[];
  /** Files already in the title's folder named after it: new ones are named apart. */
  files: string[];
}

export type JobKind = "package" | "audio" | "subtitles" | "file";

export interface PlannedJob {
  id: string;
  kind: JobKind;
  stream: StreamView;
  /** For the summary: "Add Italian audio to the package". */
  label: string;
  /** The file or folder it writes. */
  output: string;
  task: Record<string, unknown>;
  dependsOn?: string[];
}

export interface Plan {
  jobs: PlannedJob[];
  /** Reasons the batch cannot be made as chosen; submitting is blocked while there are any. */
  problems: string[];
  /** Things worth knowing that do not block. */
  warnings: string[];
}

const MP4_VIDEO = new Set(["h264", "hevc", "av1", "mpeg4", "vp9"]);

/** The files a stream can be extracted to; the first is the default. */
export function fileOptions(stream: StreamView): FileOption[] {
  switch (stream.kind) {
    case "VIDEO":
      return [
        { id: "mkv", label: "Matroska (.mkv)", ext: "mkv" },
        ...(MP4_VIDEO.has(stream.codec) ? [{ id: "mp4", label: "MP4 (.mp4)", ext: "mp4" }] : []),
      ];
    case "AUDIO": {
      const options: FileOption[] = [];
      if (stream.extension !== "mka") options.push({ id: "original", label: `Original (.${stream.extension})`, ext: stream.extension });
      options.push({ id: "mka", label: "Matroska (.mka)", ext: "mka" });
      if (stream.codec !== "aac") options.push({ id: "aac", label: "AAC (.m4a)", ext: "m4a", codec: "aac" });
      return options;
    }
    case "SUBTITLE":
      if (stream.textBased) {
        return [
          { id: "srt", label: "SubRip (.srt)", ext: "srt" },
          { id: "vtt", label: "WebVTT (.vtt)", ext: "vtt" },
          ...(stream.codec === "ass" || stream.codec === "ssa" ? [{ id: "ass", label: "ASS (.ass)", ext: "ass" }] : []),
          { id: "mks", label: "Matroska (.mks)", ext: "mks" },
        ];
      }
      return [
        ...(stream.codec === "hdmv_pgs_subtitle" ? [{ id: "sup", label: "PGS (.sup)", ext: "sup" }] : []),
        { id: "mks", label: "Matroska (.mks)", ext: "mks" },
      ];
    case "OTHER":
      return [];
  }
}

const languageNames = (() => {
  try {
    return new Intl.DisplayNames(["en"], { type: "language" });
  } catch {
    return null;
  }
})();

/** "Italian", from the stream's folder code (ISO 639-1) or its tag; null when untagged. */
export function languageName(stream: Pick<StreamView, "folder" | "language">): string | null {
  const code = stream.folder ?? stream.language;
  if (!code) return null;
  try {
    const name = languageNames?.of(code);
    return name && name.toLowerCase() !== code.toLowerCase() ? name : code;
  } catch {
    return code;
  }
}

/** "Italian audio", "Italian audio (Commento del regista)", "audio track 2": tells tracks of one language apart by title. */
export function streamLabel(stream: StreamView): string {
  const kind = stream.kind === "SUBTITLE" ? "subtitles" : stream.kind.toLowerCase();
  if (stream.kind === "VIDEO") return "the video";
  const language = languageName(stream);
  const forced = stream.forced && stream.kind === "SUBTITLE" ? "forced " : "";
  const label = language ? `${language} ${forced}${kind}` : `${forced}${kind} track ${stream.position}`;
  const title = stream.title?.trim();
  return title && title.toLowerCase() !== language?.toLowerCase() ? `${label} (${title})` : label;
}

/** Joins with the separator the server's path uses. */
export function join(folder: string, name: string): string {
  const sep = folder.includes("\\") && !folder.includes("/") ? "\\" : "/";
  const tail = sep === "\\" ? name.replace(/\//g, sep) : name;
  return folder.endsWith(sep) ? folder + tail : folder + sep + tail;
}

function unique(base: string, taken: Set<string>, separator: string): string {
  let name = base;
  for (let n = 2; taken.has(name.toLowerCase()); n++) name = `${base}${separator}${n}`;
  taken.add(name.toLowerCase());
  return name;
}

function trackFolderBase(stream: StreamView): string {
  // the planner's name: ISO 639-1, else the tag; untagged tracks are numbered
  const base = stream.folder ?? String(stream.position);
  return stream.kind === "SUBTITLE" && stream.forced ? `${base}-forced` : base;
}

function count(n: number, one: string, many = `${one}s`): string {
  return `${n} ${n === 1 ? one : many}`;
}

export function planJobs(source: SourceView, destination: Destination, selection: Selection): Plan {
  const jobs: PlannedJob[] = [];
  const problems: string[] = [];
  const warnings: string[] = [];
  const ids = new Set<string>();
  const id = (base: string) => unique(base, ids, "-");

  const streams = source.streams;
  const pick = selection.package;
  const video = pick.enabled && pick.video !== null ? streams.find((s) => s.index === pick.video && s.kind === "VIDEO" && s.packageable) : undefined;
  const audio = pick.enabled ? streams.filter((s) => s.kind === "AUDIO" && pick.audio.includes(s.index)) : [];
  const subtitles = pick.enabled ? streams.filter((s) => s.kind === "SUBTITLE" && s.packageable && pick.subtitles.includes(s.index)) : [];
  const anything = !!video || audio.length > 0 || subtitles.length > 0;
  // no video and a package already there: the picked tracks are added to it
  const adding = !video && destination.packageExists;

  if (pick.enabled && !anything) {
    problems.push("Pick at least one track to package, or turn packaging off.");
  } else if (pick.enabled && !video && audio.length === 0 && !destination.packageExists) {
    problems.push(`There is no package at ${destination.packageFolder} yet: pick a video or an audio track too, so the subtitles have one to join.`);
  } else if (pick.enabled && pick.mode === "one" && !adding) {
    if (destination.packageExists) {
      warnings.push("A package is already there: packaging again rewrites its master.m3u8, and tracks added to it since are left out of it.");
    }
    const videos = streams.filter((s) => s.kind === "VIDEO" && s.packageable);
    const what = [video ? "the video" : null, audio.length ? count(audio.length, "audio track") : null, subtitles.length ? count(subtitles.length, "subtitle track") : null].filter(Boolean);
    jobs.push({
      id: id("package"),
      kind: "package",
      stream: video ?? audio[0],
      label: `Package ${what.join(", ").replace(/, ([^,]*)$/, " and $1")} (one job)`,
      output: destination.packageFolder,
      task: {
        type: "hls",
        input: source.file,
        output: destination.packageFolder,
        // the first video is the default: name the track only when there is a choice
        ...(video ? (videos.length > 1 ? { video: { track: video.position } } : {}) : { video: false }),
        audio: audio.length ? { tracks: audio.map((s) => s.position) } : false,
        subtitles: subtitles.length ? { tracks: subtitles.map((s) => s.position) } : false,
      },
    });
  } else if (pick.enabled) {
    if (adding && pick.mode === "one") warnings.push("A package is already there: the picked tracks are added to it, one job each.");
    planPerTrack(source, destination, video, audio, subtitles, id, jobs, warnings);
  }

  // extracts write with -y: a name already in the folder would be overwritten, so it is taken
  const files = new Set<string>(destination.files.map((f) => f.toLowerCase()));
  for (const s of streams) {
    const option = fileOptions(s).find((o) => o.id === selection.files[s.index]);
    if (!option) continue;
    const suffix = s.kind === "VIDEO" ? "" : `.${s.folder ?? `${s.kind === "AUDIO" ? "audio" : "sub"}${s.position}`}${s.kind === "SUBTITLE" && s.forced ? ".forced" : ""}`;
    // Show.en.m4a and Show.en.srt live side by side; a second Show.en.srt becomes Show.en.2.srt
    const base = `${destination.fileName}${suffix}`;
    let name = `${base}.${option.ext}`;
    for (let n = 2; files.has(name.toLowerCase()); n++) name = `${base}.${n}.${option.ext}`;
    files.add(name.toLowerCase());
    const output = join(destination.folder, name);
    jobs.push({
      id: id(`file-${s.kind === "VIDEO" ? "video" : s.kind === "AUDIO" ? "audio" : "sub"}-${s.folder ?? s.position}`),
      kind: "file",
      stream: s,
      label: `Extract ${streamLabel(s)} to ${option.label}`,
      output,
      task: { type: "extract", input: source.file, output, stream: s.index, ...(option.codec ? { codec: option.codec } : {}) },
    });
  }
  return { jobs, problems, warnings };
}

/**
 * The package as a job per track: the video (or, for an audio-only package, its first audio track)
 * makes the package, every other track is added to it by a job of its own.
 */
function planPerTrack(
  source: SourceView,
  destination: Destination,
  video: StreamView | undefined,
  audio: StreamView[],
  subtitles: StreamView[],
  id: (base: string) => string,
  jobs: PlannedJob[],
  warnings: string[],
) {
  const creating = !!video || !destination.packageExists;
  // track folders the package keeps: new tracks are named apart from them
  const kept = (prefix: string) =>
    new Set(destination.packageExists && !video ? destination.tracks.filter((t) => t.startsWith(prefix)).map((t) => t.slice(prefix.length).toLowerCase()) : []);
  const taken = { audio: kept("audio/"), sub: kept("sub/") };

  let packageJob: PlannedJob | null = null;
  let tracks = audio;
  if (video) {
    if (destination.packageExists) {
      warnings.push("A package is already there: packaging the video again rewrites its master.m3u8, and tracks added to it since are left out of it.");
    }
    const videos = source.streams.filter((s) => s.kind === "VIDEO" && s.packageable);
    packageJob = {
      id: id("package"),
      kind: "package",
      stream: video,
      label: "Package the video for streaming",
      output: destination.packageFolder,
      task: {
        type: "hls",
        input: source.file,
        output: destination.packageFolder,
        ...(videos.length > 1 ? { video: { track: video.position } } : {}),
        audio: false,
        subtitles: false,
      },
    };
  } else if (creating && audio.length > 0) {
    // an audio-only package starts from its first picked track
    const first = audio[0];
    packageJob = {
      id: id("package"),
      kind: "package",
      stream: first,
      label: `Package ${streamLabel(first)} (audio only)`,
      output: destination.packageFolder,
      task: { type: "hls", input: source.file, output: destination.packageFolder, video: false, audio: { tracks: [first.position] }, subtitles: false },
    };
    taken.audio.add(trackFolderBase(first).toLowerCase());
    tracks = audio.slice(1);
  }

  const after = packageJob ? [packageJob.id] : undefined;
  if (packageJob) jobs.push(packageJob);
  // a new package takes the source's default track as its default, else the first chosen one (not
  // whichever merge finishes first); an audio-only package's own track is its default already
  const defaultTrack = creating ? (tracks.find((s) => s.isDefault) ?? (video ? tracks[0] : undefined)) : undefined;
  // packaging the video again rewrites the master; tracks then take back their folders on disk
  const onDisk = new Set(video && destination.packageExists ? destination.tracks.map((t) => t.toLowerCase()) : []);
  const replace = (folder: string) => (onDisk.has(folder.toLowerCase()) ? { replace: true } : {});
  for (const s of tracks) {
    const name = unique(trackFolderBase(s), taken.audio, "-");
    jobs.push({
      id: id(`audio-${name}`),
      kind: "audio",
      stream: s,
      label: `Add ${streamLabel(s)} to the package`,
      output: join(destination.packageFolder, `audio/${name}`),
      task: {
        type: "hls-audio",
        input: source.file,
        output: destination.packageFolder,
        track: s.position,
        name,
        ...(s === defaultTrack ? { default: true } : {}),
        ...replace(`audio/${name}`),
      },
      dependsOn: after,
    });
  }
  for (const s of subtitles) {
    const name = unique(trackFolderBase(s), taken.sub, "-");
    jobs.push({
      id: id(`sub-${name}`),
      kind: "subtitles",
      stream: s,
      label: `Add ${streamLabel(s)} to the package`,
      output: join(destination.packageFolder, `sub/${name}`),
      task: { type: "hls-subtitles", input: source.file, output: destination.packageFolder, track: s.position, name, ...(s.forced ? { forced: true } : {}), ...replace(`sub/${name}`) },
      dependsOn: after,
    });
  }
}

/** "Severance S01E03", "Arrival (2016)": how the batch and its jobs are labelled. */
export function titleLabel(title: TitleView | null, fallback: string): string {
  if (!title) return fallback;
  if (title.kind === "EPISODE") {
    const pad = (n: number | null) => String(n ?? 0).padStart(2, "0");
    return `${title.show ?? "?"} S${pad(title.season)}E${pad(title.episode)}`;
  }
  return title.year ? `${title.title ?? "?"} (${title.year})` : (title.title ?? fallback);
}

/** Labels that let the jobs of a title be found again (`GET /api/jobs?label=show=Severance`). */
export function titleLabels(title: TitleView | null): Record<string, string> {
  if (!title) return {};
  const labels: Record<string, string> =
    title.kind === "EPISODE"
      ? { media: "episode", show: title.show ?? "", season: String(title.season ?? ""), episode: String(title.episode ?? "") }
      : { media: "movie", title: title.title ?? "" };
  if (title.year) labels.year = String(title.year);
  return Object.fromEntries(Object.entries(labels).filter(([, v]) => v !== ""));
}

/** Text as a job file value: `${` would start a variable, `$${` is a literal one. */
export function literal(value: unknown): unknown {
  // a function: in a replacement string "$$" would mean one "$"
  if (typeof value === "string") return value.replaceAll("${", () => "$${");
  if (Array.isArray(value)) return value.map(literal);
  if (value && typeof value === "object") return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, literal(v)]));
  return value;
}

/** The plan as a `metopsis/v1` job file. */
export function jobFileOf(plan: Plan, meta: { group: string; labels: Record<string, string> }): string {
  const file: Record<string, unknown> = { apiVersion: "metopsis/v1", kind: "JobBatch", group: meta.group };
  if (Object.keys(meta.labels).length) file.defaults = { labels: meta.labels };
  file.jobs = plan.jobs.map((j) => ({ id: j.id, ...(j.dependsOn?.length ? { dependsOn: j.dependsOn } : {}), task: j.task }));
  const doc = new Document(literal(file));
  return doc.toString({ lineWidth: 0, flowCollectionPadding: false, indent: 2 });
}
