import { Package } from "lucide-react";
import type { ReactNode } from "react";
import type { SourceView, StreamView } from "@/api/types";
import { Segmented } from "@/components/form";
import { Button } from "@/components/ui/button";
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { Switch } from "@/components/ui/switch";
import { cn } from "@/lib/utils";
import type { PackageChoice, PackageMode } from "./plan";
import { GROUPS, StreamSummary } from "./StreamsCard";

const MODES = [
  { value: "one", label: "One job", description: "Video, audio and subtitles in one pass: the source is decoded once" },
  { value: "tracks", label: "A job per track", description: "Each track on its own: one can fail or be retried without the others" },
];

const NO_VIDEO = "none";

/**
 * The title's HLS package: which video, audio and subtitle tracks go in, and whether it is made by
 * one job or by a job per track. Image subtitles cannot go in (they would need OCR to become WebVTT).
 */
export function PackageCard({
  source,
  choice,
  packageExists,
  onChange,
}: {
  source: SourceView;
  choice: PackageChoice;
  packageExists: boolean;
  onChange(update: (choice: PackageChoice) => PackageChoice): void;
}) {
  const of = (kind: StreamView["kind"]) => source.streams.filter((s) => s.kind === kind);
  const videos = of("VIDEO").filter((s) => s.packageable);
  const audio = of("AUDIO");
  const subtitles = of("SUBTITLE");
  const set = (patch: Partial<PackageChoice>) => onChange((prev) => ({ ...prev, ...patch }));
  // updates read the latest picks: two quick clicks must not drop the first
  const toggle = (key: "audio" | "subtitles", index: number, on: boolean) =>
    onChange((prev) => ({ ...prev, [key]: on ? [...prev[key].filter((i) => i !== index), index] : prev[key].filter((i) => i !== index) }));
  const adding = packageExists && choice.video === null;

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          <Package className="size-4 text-muted-foreground" />
          Package for streaming
        </CardTitle>
        <CardDescription>
          {packageExists
            ? "A package is already there: pick tracks to add to it, or a video to package the title again."
            : "An HLS package of the title: pick the video, audio and subtitle tracks it takes."}
        </CardDescription>
        <CardAction>
          <Switch checked={choice.enabled} onCheckedChange={(enabled) => set({ enabled })} aria-label="Package for streaming" />
        </CardAction>
      </CardHeader>
      {choice.enabled && (
        <CardContent className="grid gap-5">
          <div className="grid gap-1.5">
            <Segmented label="How to make it" value={adding ? "tracks" : choice.mode} options={MODES} onChange={(v) => set({ mode: v as PackageMode })} />
            <p className="text-xs text-muted-foreground">
              {adding
                ? "Tracks are added to an existing package one job each."
                : choice.mode === "one"
                  ? "One hls job with the picked tracks: one pass over the source."
                  : "The video (or the first audio track) makes the package; each other track is added by a job of its own."}
            </p>
          </div>

          {videos.length > 0 && (
            <Group kind="VIDEO" count={videos.length}>
              <RadioGroup
                value={choice.video === null ? NO_VIDEO : String(choice.video)}
                onValueChange={(v) => set({ video: v === NO_VIDEO ? null : Number(v) })}
                aria-label="Video track"
                className="gap-0 divide-y rounded-lg border"
              >
                {videos.map((s) => (
                  <Row key={s.index} checked={choice.video === s.index}>
                    <RadioGroupItem value={String(s.index)} aria-label={`Video stream ${s.index}`} />
                    <StreamSummary stream={s} />
                  </Row>
                ))}
                <Row checked={choice.video === null}>
                  <RadioGroupItem value={NO_VIDEO} aria-label="No video" />
                  <span className="grid gap-0.5">
                    <span className="font-medium">No video</span>
                    <span className="text-xs font-normal text-muted-foreground">
                      {packageExists ? "Add the picked tracks to the package that is there" : "An audio-only package"}
                    </span>
                  </span>
                </Row>
              </RadioGroup>
            </Group>
          )}

          {audio.length > 0 && (
            <Group kind="AUDIO" count={audio.length} onAll={() => set({ audio: audio.map((s) => s.index) })} onNone={() => set({ audio: [] })}>
              <ul className="divide-y rounded-lg border">
                {audio.map((s) => (
                  <Row key={s.index} checked={choice.audio.includes(s.index)} as="li">
                    <Checkbox
                      checked={choice.audio.includes(s.index)}
                      onCheckedChange={(on) => toggle("audio", s.index, on === true)}
                      aria-label={`Audio stream ${s.index}`}
                    />
                    <StreamSummary stream={s} />
                  </Row>
                ))}
              </ul>
            </Group>
          )}

          {subtitles.length > 0 && (
            <Group
              kind="SUBTITLE"
              count={subtitles.length}
              onAll={() => set({ subtitles: subtitles.filter((s) => s.packageable).map((s) => s.index) })}
              onNone={() => set({ subtitles: [] })}
            >
              <ul className="divide-y rounded-lg border">
                {subtitles.map((s) => (
                  <Row
                    key={s.index}
                    as="li"
                    checked={choice.subtitles.includes(s.index)}
                    disabled={!s.packageable}
                    title={s.packageable ? undefined : "Image subtitles (PGS, VobSub) would need OCR to become WebVTT: extract them to a file instead"}
                  >
                    <Checkbox
                      checked={s.packageable && choice.subtitles.includes(s.index)}
                      disabled={!s.packageable}
                      onCheckedChange={(on) => toggle("subtitles", s.index, on === true)}
                      aria-label={`Subtitle stream ${s.index}`}
                    />
                    <StreamSummary stream={s} />
                    {!s.packageable && <span className="ml-auto shrink-0 text-xs text-muted-foreground">image: not for HLS</span>}
                  </Row>
                ))}
              </ul>
            </Group>
          )}
        </CardContent>
      )}
    </Card>
  );
}

function Group({ kind, count, onAll, onNone, children }: { kind: StreamView["kind"]; count: number; onAll?(): void; onNone?(): void; children: ReactNode }) {
  const { title, icon: Icon } = GROUPS.find((g) => g.kind === kind)!;
  return (
    <section aria-label={title} className="grid gap-1.5">
      <h3 className="flex items-center gap-2 text-xs font-medium tracking-wide text-muted-foreground uppercase">
        <Icon className="size-3.5" />
        {title}
        <span className="num">{count}</span>
        {onAll && (
          <span className="ml-auto flex gap-1 normal-case">
            <Button variant="ghost" size="sm" className="h-6 px-2 text-xs" onClick={onAll} aria-label={`Every ${title.toLowerCase()} track`}>
              All
            </Button>
            <Button variant="ghost" size="sm" className="h-6 px-2 text-xs" onClick={onNone} aria-label={`No ${title.toLowerCase()} track`}>
              None
            </Button>
          </span>
        )}
      </h3>
      {children}
    </section>
  );
}

/** A clickable row: the whole row is the control's label, so the target is large. */
function Row({ checked, disabled, title, as = "div", children }: { checked: boolean; disabled?: boolean; title?: string; as?: "div" | "li"; children: ReactNode }) {
  const Tag = as;
  return (
    <Tag title={title}>
      <Label
        className={cn(
          "flex min-w-0 cursor-pointer items-center gap-3 px-3 py-2.5 font-normal transition-colors hover:bg-accent/50",
          checked && "bg-accent/40",
          disabled && "cursor-default opacity-60 hover:bg-transparent",
        )}
      >
        {children}
      </Label>
    </Tag>
  );
}
