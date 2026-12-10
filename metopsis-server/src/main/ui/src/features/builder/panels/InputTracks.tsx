import { type Document, isMap } from "yaml";
import type { SourceView, StreamView } from "@/api/types";
import { FormSection } from "@/components/form";
import { Field, FieldDescription, FieldLabel } from "@/components/ui/field";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { isAbsolutePath, type Probed, useSourceProbe } from "@/features/sources/probe";
import { streamLine } from "@/features/sources/streams";
import { TrackGroup, VideoPick } from "@/features/sources/TrackList";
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
  return (
    <FormSection>
      <FormSection.Header title="Tracks" description="What the input has, as the server reads it: tick the tracks to package." />
      <FormSection.Content className="@xl:grid-cols-1">
        {videos.length > 1 && task.video !== false && (
          <VideoPick streams={videos} value={videoPick} keyOf={(s) => s.position} onChange={(p) => p !== null && pickVideo(p)} />
        )}
        {audio.length > 0 && <TrackGroup kind="AUDIO" streams={audio} picked={audioPicks} keyOf={(s) => s.position} onChange={pickAudio} />}
        {subtitles.length > 0 && (
          <TrackGroup
            kind="SUBTITLE"
            streams={subtitles}
            picked={subPicks}
            keyOf={(s) => s.position}
            onChange={pickSubs}
            usable={(s) => s.packageable}
            unusable={{ label: "image", title: "Image subtitles (PGS, VobSub) would need OCR to become WebVTT: extract them instead" }}
          />
        )}
      </FormSection.Content>
    </FormSection>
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
