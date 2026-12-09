import type { PlaybackPackageView } from "@/api/types";

/** One line of the player's event log. Fragment loads of one kind collapse into a counter. */
export interface LogEntry {
  /** ms since the player started */
  at: number;
  kind: "info" | "key" | "fragment" | "warning" | "error";
  text: string;
  /** For collapsed fragment lines: how many. */
  count?: number;
}

export const MAX_LOG = 200;

/**
 * Appends an entry, keeping the last {@link MAX_LOG}. Fragment and key lines are counted on their
 * first line instead: a stream loads hundreds of fragments, and hls.js reports the key again for
 * each one (from its cache; the key is fetched once per media playlist).
 */
export function appendLog(log: readonly LogEntry[], entry: LogEntry): LogEntry[] {
  if (entry.kind === "fragment" || entry.kind === "key") {
    const i = log.findIndex((e) => e.kind === entry.kind && e.text === entry.text);
    if (i >= 0) {
      const counted = { ...log[i], at: entry.at, count: (log[i].count ?? 1) + 1 };
      return [...log.slice(0, i), counted, ...log.slice(i + 1)];
    }
  }
  const next = [...log, entry];
  return next.length > MAX_LOG ? next.slice(next.length - MAX_LOG) : next;
}

/** The parts of hls.js event data the log reads; hls.js types are wider. */
export interface HlsEventData {
  levels?: { height?: number; bitrate?: number }[];
  audioTracks?: unknown[];
  subtitleTracks?: unknown[];
  level?: number;
  frag?: { type?: string; sn?: number | string };
  fatal?: boolean;
  details?: string;
  type?: string;
  response?: { code?: number };
}

/**
 * What an hls.js event says, for a person watching the log; null for events not worth a line.
 * Names are hls.js's {@code Hls.Events} values.
 */
export function describeEvent(event: string, data: HlsEventData, at: number): LogEntry | null {
  switch (event) {
    case "hlsManifestParsed": {
      const heights = (data.levels ?? []).map((l) => (l.height ? `${l.height}p` : "?")).join(", ");
      return {
        at,
        kind: "info",
        text: `Master playlist: ${data.levels?.length ?? 0} variants (${heights}), ${data.audioTracks?.length ?? 0} audio, ${data.subtitleTracks?.length ?? 0} subtitles`,
      };
    }
    case "hlsLevelSwitched":
      return { at, kind: "info", text: `Variant ${data.level ?? "?"} selected` };
    case "hlsKeyLoaded":
      return { at, kind: "key", text: "Content key loaded" };
    case "hlsFragLoaded": {
      const type = data.frag?.type ?? "main";
      return { at, kind: "fragment", text: `${type === "main" ? "Video" : type === "audio" ? "Audio" : "Subtitle"} segments loaded` };
    }
    case "hlsError": {
      const status = data.response?.code ? `HTTP ${data.response.code}, ` : "";
      return { at, kind: data.fatal ? "error" : "warning", text: `${data.fatal ? "Fatal: " : ""}${status}${data.details ?? data.type ?? "error"}` };
    }
    default:
      return null;
  }
}

/** Forward slashes, no trailing slash. */
function normalise(path: string): string {
  return path.replace(/\\/g, "/").replace(/\/+$/, "");
}

/**
 * The package a job's master playlist is, when it is under the media root nginx serves: what the
 * Play button of an hls job opens.
 */
export function packageOfMaster(mediaRoot: string | null, master: string, packages: readonly PlaybackPackageView[]): PlaybackPackageView | null {
  if (!mediaRoot) return null;
  // Windows paths compare without case, as its file systems do
  const fold = /^[A-Za-z]:\//.test(normalise(mediaRoot)) ? (p: string) => normalise(p).toLowerCase() : normalise;
  const root = fold(mediaRoot) + "/";
  const file = fold(master);
  if (!file.startsWith(root)) return null;
  const relative = file.slice(root.length);
  return packages.find((p) => fold(p.path) === relative) ?? null;
}

/** Link lifetimes offered, in seconds, up to the server's maximum. */
export function lifetimes(maxSeconds: number): { value: number; label: string }[] {
  const all = [
    { value: 300, label: "5 minutes" },
    { value: 1800, label: "30 minutes" },
    { value: 7200, label: "2 hours" },
    { value: 43200, label: "12 hours" },
    { value: 86400, label: "24 hours" },
  ];
  return all.filter((l) => l.value <= maxSeconds);
}
