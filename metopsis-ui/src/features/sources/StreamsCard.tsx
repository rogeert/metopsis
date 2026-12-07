import { AudioLines, Captions, Film, Package, Paperclip } from "lucide-react";
import type { SourceView, StreamView } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Toggle } from "@/components/ui/toggle";
import { cn } from "@/lib/utils";
import { type Choices, fileOptions, languageName, type StreamChoice } from "./plan";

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

const GROUPS = [
  { kind: "VIDEO", title: "Video", icon: Film },
  { kind: "AUDIO", title: "Audio", icon: AudioLines },
  { kind: "SUBTITLE", title: "Subtitles", icon: Captions },
  { kind: "OTHER", title: "Other", icon: Paperclip },
] as const;

/** Why a stream cannot go into an HLS package, or null if it can. */
function packageBlock(s: StreamView, firstVideo: number | undefined): string | null {
  if (s.kind === "OTHER") return "Attachments and data streams do not go into a package";
  if (s.kind === "SUBTITLE" && !s.textBased) return "Image subtitles (PGS, VobSub) would need OCR to become WebVTT: extract them to a file instead";
  if (s.kind === "VIDEO" && s.index !== firstVideo) return "A package has one video: the first video stream";
  return null;
}

const NONE = "none";

/** The source's streams, each with what to make of it: a track of the package, a file, or both. */
export function StreamsCard({ source, choices, onChange }: { source: SourceView; choices: Choices; onChange(update: (choices: Choices) => Choices): void }) {
  const firstVideo = source.streams.find((s) => s.kind === "VIDEO")?.index;
  const choice = (s: StreamView, from: Choices = choices): StreamChoice => from[s.index] ?? { hls: false, file: null };
  // updates read the latest choices: two quick clicks must not drop the first
  const set = (s: StreamView, patch: Partial<StreamChoice>) => onChange((prev) => ({ ...prev, [s.index]: { ...choice(s, prev), ...patch } }));
  const streamAll = () =>
    onChange((prev) => {
      const next: Choices = { ...prev };
      for (const s of source.streams) if (s.packageable && !packageBlock(s, firstVideo)) next[s.index] = { ...choice(s, prev), hls: true };
      return next;
    });
  const any = Object.values(choices).some((c) => c.hls || c.file);

  return (
    <Card>
      <CardHeader>
        <CardTitle>Streams</CardTitle>
        <CardDescription>
          Pick what to make of each: <strong className="font-medium text-foreground">Package</strong> puts it in the title's HLS package (each track is a job of its own),{" "}
          <strong className="font-medium text-foreground">File</strong> extracts it next to it.
        </CardDescription>
        <CardAction className="flex gap-2">
          <Button variant="outline" size="sm" onClick={streamAll}>
            <Package />
            Package all
          </Button>
          {any && (
            <Button variant="ghost" size="sm" onClick={() => onChange(() => ({}))}>
              Clear
            </Button>
          )}
        </CardAction>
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
                {streams.map((s) => (
                  <StreamRow key={s.index} stream={s} choice={choice(s)} block={packageBlock(s, firstVideo)} onChange={(patch) => set(s, patch)} />
                ))}
              </ul>
            </section>
          );
        })}
      </CardContent>
    </Card>
  );
}

function StreamRow({ stream: s, choice, block, onChange }: { stream: StreamView; choice: StreamChoice; block: string | null; onChange(patch: Partial<StreamChoice>): void }) {
  const options = fileOptions(s);
  const language = s.kind === "VIDEO" || s.kind === "OTHER" ? null : languageName(s);
  const picked = choice.hls || !!choice.file;
  return (
    <li className={cn("flex flex-wrap items-center gap-x-4 gap-y-2 px-3 py-2.5 transition-colors", picked && "bg-accent/40")}>
      <div className="grid min-w-0 flex-1 basis-64 gap-0.5">
        <div className="flex min-w-0 flex-wrap items-center gap-1.5">
          <span className="num font-mono text-xs text-muted-foreground" title="Stream index">#{s.index}</span>
          <span className="truncate font-medium">{language ?? (s.kind === "VIDEO" ? `${s.width ?? "?"}×${s.height ?? "?"}` : s.kind === "OTHER" ? codecName(s.codec) : "No language")}</span>
          {s.title && <span className="min-w-0 truncate text-sm text-muted-foreground">{s.title}</span>}
          {s.isDefault && <Badge variant="secondary">default</Badge>}
          {s.forced && <Badge variant="secondary">forced</Badge>}
          {s.hdr && <Badge variant="outline">HDR</Badge>}
        </div>
        <span className="truncate text-xs text-muted-foreground">{details(s)}</span>
      </div>
      <div className="flex items-center gap-2">
        <Toggle
          variant="outline"
          size="sm"
          pressed={choice.hls}
          disabled={!!block}
          onPressedChange={(hls) => onChange({ hls })}
          title={block ?? (choice.hls ? "In the package" : "Put it in the title's HLS package")}
          aria-label={`Package ${language ?? s.kind.toLowerCase()} stream ${s.index}`}
          className="data-[state=on]:border-primary data-[state=on]:bg-primary data-[state=on]:text-primary-foreground"
        >
          <Package />
          Package
        </Toggle>
        {options.length > 0 && (
          <Select value={choice.file ?? NONE} onValueChange={(v) => onChange({ file: v === NONE ? null : v })}>
            <SelectTrigger size="sm" className={cn("w-40", choice.file && "border-primary")} aria-label={`Extract stream ${s.index} to a file`}>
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
        )}
      </div>
    </li>
  );
}
