import type { ReactNode } from "react";
import { type Document, isMap } from "yaml";
import type { SourceView, StreamView } from "@/api/types";
import { FormSection } from "@/components/form";
import { Checkbox } from "@/components/ui/checkbox";
import { Field, FieldDescription, FieldLabel } from "@/components/ui/field";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { cn } from "@/lib/utils";
import { isAbsolutePath, type Probed, useSourceProbe } from "@/features/sources/probe";
import { GROUPS, StreamSummary, streamLine } from "@/features/sources/streams";
import { useBound } from "../bound";
import { isObject } from "../model/jobFile";
import { deleteIn, nodeAt, setIn } from "../model/yamlDoc";
import { useBuilder } from "../store";
import { useValue } from "../useJobFile";

/**
 * The file a task's `input` names, with the file's `vars` and the submit-time variables filled in;
 * null when it is not a plain absolute path (an `${env:...}` variable, a URL, a relative path).
 */
export function resolveInput(input: unknown, vars: unknown, overrides: readonly { name: string; value: string }[]): string | null {
  if (typeof input !== "string" || !input.trim()) return null;
  const values = new Map<string, string>();
  if (isObject(vars)) for (const [k, v] of Object.entries(vars)) if (typeof v === "string" || typeof v === "number") values.set(k, String(v));
  for (const o of overrides) if (o.name.trim()) values.set(o.name.trim(), o.value);
  const path = input.trim().replace(/\$\{([A-Za-z0-9_.-]+)\}/g, (all, name: string) => values.get(name) ?? all);
  return path.includes("${") || !isAbsolutePath(path) ? null : path;
}

/** The tracks of the task's input (in scope), read by the server when it is a file of a source folder. */
export function useInputTracks(): Probed & { file: string | null } {
  const { value: input } = useBound(["input"]);
  const root = useValue();
  const overrides = useBuilder((s) => s.overrides);
  const file = resolveInput(input, isObject(root) ? root.vars : undefined, overrides);
  return { file, ...useSourceProbe(file) };
}

/** Why no tracks are shown, in a line, or null while there is nothing to say. */
function Unavailable({ probed }: { probed: Probed & { file: string | null } }) {
  if (!probed.file) return null;
  if (probed.loading) return <Skeleton className="col-span-full h-16 w-full" />;
  if (probed.error) {
    return <FieldDescription className="col-span-full text-xs">The input's tracks are not shown: {probed.error.split("\n")[0]}</FieldDescription>;
  }
  return null;
}

function Row({ checked, disabled, title, children }: { checked: boolean; disabled?: boolean; title?: string; children: ReactNode }) {
  return (
    <Label
      title={title}
      className={cn(
        "flex min-w-0 cursor-pointer items-center gap-3 px-3 py-2 font-normal transition-colors hover:bg-accent/50",
        checked && "bg-accent/40",
        disabled && "cursor-default opacity-60 hover:bg-transparent",
      )}
    >
      {children}
    </Label>
  );
}

const positions = (value: unknown): number[] | null =>
  Array.isArray(value) ? value.filter((v): v is number => typeof v === "number" && Number.isInteger(v)) : null;

/**
 * An `hls` task's tracks, as the input has them: one video (when it has several), the audio and
 * subtitle tracks to package. All of a kind ticked is the default (no key); some writes
 * `tracks: [...]`; none writes `false`.
 */
export function HlsTracksField() {
  const probed = useInputTracks();
  const { path, value } = useBound([]);
  const task = (value ?? {}) as Record<string, unknown>;
  const source = probed.source;
  if (!probed.file) return null;
  if (!source) {
    return (
      <FormSection>
        <FormSection.Header title="Tracks" description="The input's video, audio and subtitle tracks to package." />
        <FormSection.Content>
          <Unavailable probed={probed} />
        </FormSection.Content>
      </FormSection>
    );
  }
  const edit = (change: (doc: Document) => void) => useBuilder.getState().edit(change);
  const videos = source.streams.filter((s) => s.kind === "VIDEO" && s.packageable);
  const audio = source.streams.filter((s) => s.kind === "AUDIO");
  const subtitles = source.streams.filter((s) => s.kind === "SUBTITLE");
  const text = subtitles.filter((s) => s.packageable);

  const videoPick = isObject(task.video) && typeof task.video.track === "number" ? task.video.track : task.video === false ? null : 1;
  const audioOn = task.audio !== false;
  const audioPicks = audioOn ? (positions(isObject(task.audio) ? task.audio.tracks : null) ?? audio.map((s) => s.position)) : [];
  const subsOn = task.subtitles !== false;
  const subPicks = subsOn ? (positions(isObject(task.subtitles) ? task.subtitles.tracks : null) ?? text.map((s) => s.position)) : [];

  const pickAudio = (next: number[]) =>
    edit((doc) => {
      if (next.length === 0) return setIn(doc, [...path, "audio"], false);
      if (!isObject(task.audio)) deleteIn(doc, [...path, "audio"]);
      deleteIn(doc, [...path, "audio", "languages"]);
      if (next.length === audio.length) deleteIn(doc, [...path, "audio", "tracks"]);
      else setIn(doc, [...path, "audio", "tracks"], [...next].sort((a, b) => a - b), { flow: true });
      // a mapping left empty says nothing: the default, all audio
      const left = nodeAt(doc, [...path, "audio"]);
      if (isMap(left) && left.items.length === 0) deleteIn(doc, [...path, "audio"]);
    });
  const pickSubs = (next: number[]) =>
    edit((doc) => {
      if (next.length === 0) setIn(doc, [...path, "subtitles"], false);
      else if (next.length === text.length) deleteIn(doc, [...path, "subtitles"]);
      else setIn(doc, [...path, "subtitles"], { tracks: [...next].sort((a, b) => a - b) }, { flow: true });
    });
  const pickVideo = (position: number) =>
    edit((doc) => {
      if (position === 1) deleteIn(doc, [...path, "video"]);
      else setIn(doc, [...path, "video"], { track: position }, { flow: true });
    });
  const toggle = (list: number[], position: number, on: boolean) => (on ? [...list.filter((p) => p !== position), position] : list.filter((p) => p !== position));

  return (
    <FormSection>
      <FormSection.Header title="Tracks" description={`What ${source.path.split("/").at(-1)} has, as the server reads it: tick the tracks to package.`} />
      <FormSection.Content className="@xl:grid-cols-1">
        {videos.length > 1 && task.video !== false && (
          <Kind kind="VIDEO">
            <RadioGroup value={String(videoPick)} onValueChange={(v) => pickVideo(Number(v))} aria-label="Video track" className="gap-0 divide-y rounded-lg border">
              {videos.map((s) => (
                <Row key={s.index} checked={videoPick === s.position}>
                  <RadioGroupItem value={String(s.position)} aria-label={`Video stream ${s.index}`} />
                  <StreamSummary stream={s} />
                </Row>
              ))}
            </RadioGroup>
          </Kind>
        )}
        {audio.length > 0 && (
          <Kind kind="AUDIO">
            <ul className="divide-y rounded-lg border">
              {audio.map((s) => (
                <li key={s.index}>
                  <Row checked={audioPicks.includes(s.position)}>
                    <Checkbox checked={audioPicks.includes(s.position)} onCheckedChange={(on) => pickAudio(toggle(audioPicks, s.position, on === true))} aria-label={`Audio stream ${s.index}`} />
                    <StreamSummary stream={s} />
                  </Row>
                </li>
              ))}
            </ul>
          </Kind>
        )}
        {subtitles.length > 0 && (
          <Kind kind="SUBTITLE">
            <ul className="divide-y rounded-lg border">
              {subtitles.map((s) => (
                <li key={s.index}>
                  <Row
                    checked={s.packageable && subPicks.includes(s.position)}
                    disabled={!s.packageable}
                    title={s.packageable ? undefined : "Image subtitles (PGS, VobSub) would need OCR to become WebVTT: extract them instead"}
                  >
                    <Checkbox
                      checked={s.packageable && subPicks.includes(s.position)}
                      disabled={!s.packageable}
                      onCheckedChange={(on) => pickSubs(toggle(subPicks, s.position, on === true))}
                      aria-label={`Subtitle stream ${s.index}`}
                    />
                    <StreamSummary stream={s} />
                    {!s.packageable && <span className="ml-auto shrink-0 text-xs text-muted-foreground">image</span>}
                  </Row>
                </li>
              ))}
            </ul>
          </Kind>
        )}
      </FormSection.Content>
    </FormSection>
  );
}

function Kind({ kind, children }: { kind: StreamView["kind"]; children: ReactNode }) {
  const { title, icon: Icon } = GROUPS.find((g) => g.kind === kind)!;
  return (
    <section aria-label={title} className="grid gap-1.5">
      <h3 className="flex items-center gap-2 text-xs font-medium tracking-wide text-muted-foreground uppercase">
        <Icon className="size-3.5" />
        {title}
      </h3>
      {children}
    </section>
  );
}

/**
 * One stream of the input as a select, when its tracks are known: `track` (a position among the
 * kind's streams) for track jobs, `stream` (the absolute index) for extracts. Null otherwise, so
 * the form shows its number field.
 */
export function StreamSelectField({
  name,
  label,
  source,
  kind,
}: {
  name: "track" | "stream";
  label: string;
  source: SourceView;
  kind: "AUDIO" | "SUBTITLE" | null;
}) {
  const { value, set } = useBound([name]);
  const streams = source.streams.filter((s) => (kind ? s.kind === kind : s.kind !== "OTHER"));
  const keyOf = (s: StreamView) => (name === "track" ? s.position : s.index);
  const current = typeof value === "number" ? String(value) : "";
  return (
    <Field className="col-span-full">
      <FieldLabel>{label}</FieldLabel>
      <Select value={current} onValueChange={(v) => set(Number(v))}>
        <SelectTrigger className="w-full" aria-label={label}>
          <SelectValue placeholder="Pick a track" />
        </SelectTrigger>
        <SelectContent>
          {streams.map((s) => (
            <SelectItem key={s.index} value={String(keyOf(s))}>
              <span className="num font-mono text-xs text-muted-foreground">#{s.index}</span>
              <span className="truncate">{streamLine(s)}</span>
            </SelectItem>
          ))}
        </SelectContent>
      </Select>
      <FieldDescription className="text-xs">As the server reads the input; written as {name}: {current || "?"}.</FieldDescription>
    </Field>
  );
}

export { Unavailable };
