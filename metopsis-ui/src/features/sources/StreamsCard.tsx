import { AudioLines, Captions, Film, Paperclip } from "lucide-react";
import type { SourceView, StreamView } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { cn } from "@/lib/utils";
import { fileOptions, languageName, type Selection } from "./plan";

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

/** A stream as both cards show it: index, language (or size), title and flags, then its details. */
export function StreamSummary({ stream: s }: { stream: StreamView }) {
  const language = s.kind === "VIDEO" || s.kind === "OTHER" ? null : languageName(s);
  return (
    <span className="grid min-w-0 gap-0.5">
      <span className="flex min-w-0 flex-wrap items-center gap-1.5">
        <span className="num font-mono text-xs text-muted-foreground" title="Stream index">#{s.index}</span>
        <span className="truncate font-medium">
          {language ?? (s.kind === "VIDEO" ? `${s.width ?? "?"}×${s.height ?? "?"}` : s.kind === "OTHER" ? codecName(s.codec) : "No language")}
        </span>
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

const NONE = "none";

/** Every stream of the source, each of which can be extracted to a file of its own. */
export function StreamsCard({
  source,
  files,
  onChange,
}: {
  source: SourceView;
  files: Selection["files"];
  onChange(update: (files: Selection["files"]) => Selection["files"]): void;
}) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>Extract to files</CardTitle>
        <CardDescription>Any stream as a file of its own, next to the package: a dub as .mka, subtitles as .srt, the video as .mkv. One job each.</CardDescription>
      </CardHeader>
      <CardContent className="grid gap-5">
        {GROUPS.map(({ kind, title, icon: Icon }) => {
          const streams = source.streams.filter((s) => s.kind === kind);
          if (!streams.length) return null;
          return (
            <section key={kind} aria-label={title} className="grid gap-1.5">
              <h3 className="flex items-center gap-2 text-xs font-medium tracking-wide text-muted-foreground uppercase">
                <Icon className="size-3.5" />
                {title}
                <span className="num">{streams.length}</span>
              </h3>
              <ul className="divide-y rounded-lg border">
                {streams.map((s) => {
                  const options = fileOptions(s);
                  const file = files[s.index] ?? null;
                  return (
                    <li key={s.index} className={cn("flex flex-wrap items-center gap-x-4 gap-y-2 px-3 py-2.5 transition-colors", file && "bg-accent/40")}>
                      <div className="min-w-0 flex-1 basis-64">
                        <StreamSummary stream={s} />
                      </div>
                      {options.length > 0 ? (
                        // updates read the latest files: two quick choices must not drop the first
                        <Select value={file ?? NONE} onValueChange={(v) => onChange((prev) => ({ ...prev, [s.index]: v === NONE ? null : v }))}>
                          <SelectTrigger size="sm" className={cn("w-40", file && "border-primary")} aria-label={`Extract stream ${s.index} to a file`}>
                            <SelectValue />
                          </SelectTrigger>
                          <SelectContent>
                            <SelectItem value={NONE}>No file</SelectItem>
                            {options.map((o) => (
                              <SelectItem key={o.id} value={o.id}>
                                {o.label}
                              </SelectItem>
                            ))}
                          </SelectContent>
                        </Select>
                      ) : (
                        <span className="text-xs text-muted-foreground">Cannot be extracted</span>
                      )}
                    </li>
                  );
                })}
              </ul>
            </section>
          );
        })}
      </CardContent>
    </Card>
  );
}
