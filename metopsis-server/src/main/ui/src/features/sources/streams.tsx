import { AudioLines, Captions, Film, Paperclip } from "lucide-react";
import type { StreamView } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { languageName } from "./plan";

const CODECS: Record<string, string> = {
  h264: "H.264", hevc: "HEVC", av1: "AV1", vp9: "VP9", mpeg2video: "MPEG-2", mpeg4: "MPEG-4",
  aac: "AAC", ac3: "AC-3", eac3: "E-AC-3", dts: "DTS", truehd: "TrueHD", flac: "FLAC", opus: "Opus", mp3: "MP3", vorbis: "Vorbis",
  subrip: "SubRip", ass: "ASS", ssa: "SSA", webvtt: "WebVTT", mov_text: "MP4 text", hdmv_pgs_subtitle: "PGS", dvd_subtitle: "VobSub", dvb_subtitle: "DVB",
};

export const codecName = (codec: string) => CODECS[codec] ?? codec;

function channels(s: StreamView): string | null {
  const layout = s.channelLayout?.replace(/\(.*\)$/, "");
  if (layout && /^\d\.\d/.test(layout)) return layout;
  switch (s.channels) {
    case null:
      return null;
    case 1:
      return "mono";
    case 2:
      return "stereo";
    case 6:
      return "5.1";
    case 8:
      return "7.1";
    default:
      return `${s.channels} ch`;
  }
}

/** "HEVC · 1920×1080 · 23.976 fps", "E-AC-3 · 5.1 · 48 kHz · 640 kb/s", "PGS · image". */
export function details(s: StreamView): string {
  const parts = [codecName(s.codec)];
  if (s.kind === "VIDEO") {
    if (s.width && s.height) parts.push(`${s.width}×${s.height}`);
    if (s.frameRate) parts.push(`${Number(s.frameRate.toFixed(3))} fps`);
  }
  if (s.kind === "AUDIO") {
    const c = channels(s);
    if (c) parts.push(c);
    if (s.sampleRate) parts.push(`${s.sampleRate / 1000} kHz`);
  }
  if (s.kind === "SUBTITLE") parts.push(s.textBased ? "text" : "image");
  if (s.bitRate) parts.push(`${Math.round(s.bitRate / 1000)} kb/s`);
  return parts.join(" · ");
}

/** "Italian", "1280×720", "No language": what a stream is called in a list. */
export function streamName(s: StreamView): string {
  const language = s.kind === "VIDEO" || s.kind === "OTHER" ? null : languageName(s);
  return language ?? (s.kind === "VIDEO" ? `${s.width ?? "?"}×${s.height ?? "?"}` : s.kind === "OTHER" ? codecName(s.codec) : "No language");
}

/** "Italian · Commento del regista · AC-3 · 5.1": one line, for selects. */
export function streamLine(s: StreamView): string {
  return [streamName(s), s.title, details(s), s.isDefault ? "default" : null, s.forced ? "forced" : null].filter(Boolean).join(" · ");
}

/** A stream in a list: index, name, title and flags, then its details. */
export function StreamSummary({ stream: s }: { stream: StreamView }) {
  return (
    <span className="grid min-w-0 gap-0.5">
      <span className="flex min-w-0 flex-wrap items-center gap-1.5">
        <span className="num font-mono text-xs text-muted-foreground" title="Stream index">
          #{s.index}
        </span>
        <span className="truncate font-medium">{streamName(s)}</span>
        {s.title && <span className="min-w-0 truncate text-sm font-normal text-muted-foreground">{s.title}</span>}
        {s.isDefault && <Badge variant="secondary">default</Badge>}
        {s.forced && <Badge variant="secondary">forced</Badge>}
        {s.hdr && <Badge variant="outline">HDR</Badge>}
      </span>
      <span className="truncate text-xs font-normal text-muted-foreground">{details(s)}</span>
    </span>
  );
}

export const GROUPS = [
  { kind: "VIDEO", title: "Video", icon: Film },
  { kind: "AUDIO", title: "Audio", icon: AudioLines },
  { kind: "SUBTITLE", title: "Subtitles", icon: Captions },
  { kind: "OTHER", title: "Other", icon: Paperclip },
] as const;
