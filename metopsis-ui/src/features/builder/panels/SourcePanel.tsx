import { FileVideo, Plus, X } from "lucide-react";
import { type ReactNode, useEffect, useId, useMemo, useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { PlacementView, SourceView, StreamView } from "@/api/types";
import { Segmented } from "@/components/form";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardAction, CardContent, CardDescription, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { Field, FieldDescription, FieldLabel } from "@/components/ui/field";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { Skeleton } from "@/components/ui/skeleton";
import { duration } from "@/lib/format";
import { cn } from "@/lib/utils";
import { type Destination, fileOptions, jobFileOf, join, literal, type Plan, planJobs, type Selection, titleLabel, titleLabels } from "@/features/sources/plan";
import { useSourceProbe } from "@/features/sources/probe";
import { codecName, GROUPS, StreamSummary } from "@/features/sources/streams";
import { jobsOf } from "../model/jobFile";
import { appendIn } from "../model/yamlDoc";
import { replaceText, useBuilder } from "../store";
import { checkedOf, useValue } from "../useJobFile";

type Make = "one" | "tracks" | "files";

const MAKES = [
  { value: "one", label: "One job", description: "One package with the picked tracks: the source is decoded once" },
  { value: "tracks", label: "A job per track", description: "A package job, then one job per track: each can fail or be retried alone" },
  { value: "files", label: "Files", description: "Each picked track extracted to a file of its own" },
];

const HINTS: Record<Make, string> = {
  one: "One HLS job with the picked video, audio and subtitles.",
  tracks: "The video (or the first audio track) makes the package; every other track is added by a job of its own.",
  files: "Each picked track as a file next to the package: audio as it is, subtitles as .srt (PGS as .sup), the video as .mkv.",
};

/**
 * Jobs from a source file (opened from the Sources page): its tracks, detected by the server, to
 * pick from, and what to make of them, added to the file being built. Everything after (encoding
 * settings, order, the dry run) is the builder's as usual.
 */
export function SourcePanel({ file, onClose }: { file: string; onClose(): void }) {
  const { source, error } = useSourceProbe(file);
  const name = file.split(/[\\/]/).at(-1) ?? file;
  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex min-w-0 items-center gap-2">
          <FileVideo className="size-4 shrink-0 text-muted-foreground" />
          <span className="truncate">{name}</span>
        </CardTitle>
        <CardDescription>{source ? summary(source) : error ? "Cannot read this file" : "Reading its tracks…"}</CardDescription>
        <CardAction>
          <Button variant="ghost" size="icon-sm" onClick={onClose} aria-label="Close the source">
            <X />
          </Button>
        </CardAction>
      </CardHeader>
      {error && (
        <CardContent>
          <Alert variant="destructive">
            <AlertTitle>The server cannot read the tracks</AlertTitle>
            <AlertDescription className="whitespace-pre-line">{error}</AlertDescription>
          </Alert>
        </CardContent>
      )}
      {!source && !error && (
        <CardContent className="grid gap-2">
          <Skeleton className="h-8 w-64" />
          <Skeleton className="h-40 w-full" />
        </CardContent>
      )}
      {/* keyed: another file starts from its own tracks */}
      {source && <Picker key={source.file} source={source} onAdded={onClose} />}
    </Card>
  );
}

function summary(source: SourceView): string {
  const count = (kind: string) => source.streams.filter((s) => s.kind === kind).length;
  const video = source.streams.find((s) => s.kind === "VIDEO");
  return [
    video ? `${codecName(video.codec)} ${video.width ?? "?"}×${video.height ?? "?"}` : "no video",
    `${count("AUDIO")} audio`,
    `${count("SUBTITLE")} subtitles`,
    source.durationMillis != null ? duration(source.durationMillis) : null,
  ]
    .filter(Boolean)
    .join(" · ");
}

function stem(file: string): string {
  const name = file.split(/[\\/]/).at(-1) ?? file;
  return name.includes(".") ? name.slice(0, name.lastIndexOf(".")) : name;
}

function folderOf(file: string): string {
  const i = Math.max(file.lastIndexOf("/"), file.lastIndexOf("\\"));
  return i > 0 ? file.slice(0, i) : file;
}

/**
 * Where the jobs write: the library's folder for the title the file name suggests (when the server
 * has a library), else a folder next to the source; editable. What is there already (a package,
 * files) is asked of the server for the folder as it stands, so nothing is packaged over by mistake.
 */
function useOutput(source: SourceView) {
  const [folder, setFolder] = useState<string | null>(null);
  const [fileName, setFileName] = useState(stem(source.file));
  const [inspected, setInspected] = useState<{ key: string; view: PlacementView | null; error: string | null } | null>(null);

  useEffect(() => {
    let current = true;
    const fallback = () => current && setFolder(join(folderOf(source.file), stem(source.file)));
    if (!source.title) {
      fallback();
      return;
    }
    void api
      .POST("/api/library:place", { body: { title: source.title, folderTemplate: null, fileTemplate: null } })
      .then(({ data }) => {
        if (!current) return;
        if (!data) return fallback();
        setFolder(data.folder);
        setFileName(data.fileName);
      })
      .catch(fallback);
    return () => {
      current = false;
    };
  }, [source]);

  const key = folder?.trim() ? JSON.stringify([folder.trim(), fileName]) : null;
  useEffect(() => {
    if (!key) return;
    let current = true;
    const timer = setTimeout(() => {
      const [f, n] = JSON.parse(key) as [string, string];
      void api.POST("/api/library:inspect", { body: { folder: f, fileName: n } }).then(({ data, error }) => {
        if (current) setInspected({ key, view: data ?? null, error: data ? null : ((error as { detail?: string } | undefined)?.detail ?? "The server cannot use this folder") });
      });
    }, 300);
    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [key]);

  const answered = key !== null && inspected?.key === key;
  const view = answered ? inspected.view : null;
  const destination: Destination | null = view
    ? { folder: view.folder, packageFolder: view.packageFolder, fileName: view.fileName, packageExists: view.packageExists, tracks: view.tracks, files: view.files }
    : null;
  return { folder, setFolder, destination, error: answered ? inspected.error : null, view };
}

/** The picks, made into jobs and added to the file being built. */
function Picker({ source, onAdded }: { source: SourceView; onAdded(): void }) {
  const of = (kind: StreamView["kind"]) => source.streams.filter((s) => s.kind === kind);
  const videos = of("VIDEO").filter((s) => s.packageable);
  const [make, setMake] = useState<Make>("one");
  const [video, setVideo] = useState<number | null>(videos[0]?.index ?? null);
  const [audio, setAudio] = useState<number[]>(() => of("AUDIO").map((s) => s.index));
  const [subtitles, setSubtitles] = useState<number[]>(() => of("SUBTITLE").filter((s) => s.packageable).map((s) => s.index));
  const output = useOutput(source);
  const folderId = useId();

  const selection: Selection = useMemo(() => {
    if (make === "files") {
      const picked = [video, ...audio, ...subtitles].filter((i): i is number => i !== null);
      const files = Object.fromEntries(
        picked.map((i) => [i, fileOptions(source.streams.find((s) => s.index === i) as StreamView)[0]?.id ?? null]),
      );
      return { package: { enabled: false, mode: "one", video: null, audio: [], subtitles: [] }, files };
    }
    return { package: { enabled: true, mode: make, video, audio, subtitles }, files: {} };
  }, [make, video, audio, subtitles, source]);
  const plan = output.destination ? planJobs(source, output.destination, selection) : null;
  const jobs = plan?.jobs ?? [];
  const blocked = !plan || jobs.length === 0 || plan.problems.length > 0;
  const hasJobs = jobsOf(useValue()).length > 0;

  const toggle = (set: (f: (prev: number[]) => number[]) => void, index: number, on: boolean) =>
    set((prev) => (on ? [...prev.filter((i) => i !== index), index] : prev.filter((i) => i !== index)));
  // files can be made of image subtitles too (.sup); a package cannot take them
  const usable = (s: StreamView) => make === "files" || s.packageable;

  return (
    <>
      <CardContent className="@container grid gap-5">
        <div className="grid gap-1.5">
          <Segmented label="What to make" value={make} options={MAKES} onChange={(v) => setMake(v as Make)} />
          <p className="text-xs text-muted-foreground">{HINTS[make]}</p>
        </div>

        {videos.length > 0 && (
          <Group kind="VIDEO" count={videos.length}>
            <RadioGroup value={video === null ? "none" : String(video)} onValueChange={(v) => setVideo(v === "none" ? null : Number(v))} aria-label="Video track" className="gap-0 divide-y rounded-lg border">
              {videos.map((s) => (
                <Row key={s.index} checked={video === s.index}>
                  <RadioGroupItem value={String(s.index)} aria-label={`Video stream ${s.index}`} />
                  <StreamSummary stream={s} />
                </Row>
              ))}
              <Row checked={video === null}>
                <RadioGroupItem value="none" aria-label="No video" />
                <span className="font-medium">No video</span>
              </Row>
            </RadioGroup>
          </Group>
        )}

        {(["AUDIO", "SUBTITLE"] as const).map((kind) => {
          const streams = of(kind);
          if (!streams.length) return null;
          const picked = kind === "AUDIO" ? audio : subtitles;
          const set = kind === "AUDIO" ? setAudio : setSubtitles;
          return (
            <Group key={kind} kind={kind} count={streams.length} onAll={() => set(streams.filter(usable).map((s) => s.index))} onNone={() => set([])}>
              <ul className="divide-y rounded-lg border">
                {streams.map((s) => (
                  <li key={s.index} title={usable(s) ? undefined : "Image subtitles (PGS, VobSub) would need OCR to become WebVTT: make Files of them instead"}>
                    <Row checked={picked.includes(s.index) && usable(s)} disabled={!usable(s)}>
                      <Checkbox
                        checked={picked.includes(s.index) && usable(s)}
                        disabled={!usable(s)}
                        onCheckedChange={(on) => toggle(set, s.index, on === true)}
                        aria-label={`${kind === "AUDIO" ? "Audio" : "Subtitle"} stream ${s.index}`}
                      />
                      <StreamSummary stream={s} />
                      {!usable(s) && <span className="ml-auto shrink-0 text-xs text-muted-foreground">image: Files only</span>}
                    </Row>
                  </li>
                ))}
              </ul>
            </Group>
          );
        })}

        <Field>
          <FieldLabel htmlFor={folderId}>Output folder</FieldLabel>
          <Input id={folderId} className="font-mono text-xs" value={output.folder ?? ""} onChange={(e) => output.setFolder(e.target.value)} placeholder="Finding the title's folder…" />
          <FieldDescription className="flex flex-wrap items-center gap-1.5">
            {output.error ? (
              <span className="text-destructive">{output.error}</span>
            ) : output.view ? (
              <>
                <span>The package goes to {output.view.packageFolder}</span>
                <Badge variant={output.view.packageExists ? "secondary" : "outline"}>
                  {output.view.packageExists ? `package exists · ${output.view.tracks.length} tracks` : "new"}
                </Badge>
              </>
            ) : (
              "Checking the folder…"
            )}
          </FieldDescription>
        </Field>

        {plan?.problems.map((p) => (
          <Alert key={p} variant="destructive">
            <AlertDescription>{p}</AlertDescription>
          </Alert>
        ))}
        {plan?.warnings.map((w) => (
          <Alert key={w}>
            <AlertDescription>{w}</AlertDescription>
          </Alert>
        ))}
      </CardContent>
      <CardFooter className="flex flex-wrap items-center justify-between gap-3">
        <span className="min-w-0 text-sm text-muted-foreground">{jobs.length ? jobs.map((j) => j.label).join(" · ") : "Pick tracks to make jobs of."}</span>
        <span className="flex gap-2">
          {/* a draft with jobs already: start a new batch for this title (Undo brings the draft back), or add to it */}
          {hasJobs && (
            <Button variant="outline" onClick={() => addJobs(plan as Plan, source, onAdded, "append")} disabled={blocked}>
              Add to this file
            </Button>
          )}
          <Button onClick={() => addJobs(plan as Plan, source, onAdded, "new")} disabled={blocked}>
            <Plus />
            {hasJobs ? "New file" : jobs.length === 1 ? "Add 1 job" : `Add ${jobs.length} jobs`}
          </Button>
        </span>
      </CardFooter>
    </>
  );
}

/**
 * Adds the planned jobs to the file being built: an empty file becomes the batch (group and
 * labels from the title); otherwise the jobs are appended, their ids made unique in the file.
 */
export function addJobs(plan: Plan, source: SourceView, done: () => void, how: "new" | "append" = "append") {
  const { value } = checkedOf(useBuilder.getState().text);
  const existing = jobsOf(value);
  const label = source.title ? titleLabel(source.title, stem(source.file)) : stem(source.file);
  if (existing.length === 0 || how === "new") {
    const now = new Date();
    replaceText(jobFileOf(plan, { group: `${label} ${now.toLocaleDateString("sv")} ${now.toTimeString().slice(0, 5)}`, labels: titleLabels(source.title) }));
  } else {
    const taken = new Set(existing.map((j) => (typeof j.id === "string" ? j.id : "")));
    const renamed = new Map<string, string>();
    for (const j of plan.jobs) {
      let id = j.id;
      for (let n = 2; taken.has(id); n++) id = `${j.id}-${n}`;
      taken.add(id);
      renamed.set(j.id, id);
    }
    useBuilder.getState().edit((doc) => {
      for (const j of plan.jobs) {
        const deps = (j.dependsOn ?? []).map((d) => renamed.get(d) ?? d);
        appendIn(doc, ["jobs"], literal({ id: renamed.get(j.id), ...(deps.length ? { dependsOn: deps } : {}), task: j.task }));
      }
    });
    useBuilder.getState().openJob(existing.length);
  }
  toast.success(`${plan.jobs.length} ${plan.jobs.length === 1 ? "job" : "jobs"} added from ${source.path.split("/").at(-1)}`);
  done();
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

/** A clickable row: the whole row is the control's label. */
function Row({ checked, disabled, children }: { checked: boolean; disabled?: boolean; children: ReactNode }) {
  return (
    <Label
      className={cn(
        "flex min-w-0 cursor-pointer items-center gap-3 px-3 py-2.5 font-normal transition-colors hover:bg-accent/50",
        checked && "bg-accent/40",
        disabled && "cursor-default opacity-60 hover:bg-transparent",
      )}
    >
      {children}
    </Label>
  );
}
