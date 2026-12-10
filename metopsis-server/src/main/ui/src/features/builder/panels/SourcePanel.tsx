import { FileVideo, Plus, X } from "lucide-react";
import { useEffect, useId, useMemo, useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { PlacementView, SourceView, StreamView } from "@/api/types";
import { OptionCards } from "@/components/form";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardAction, CardContent, CardDescription, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, FieldDescription, FieldLabel } from "@/components/ui/field";
import { Input } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/skeleton";
import { duration } from "@/lib/format";
import { type Destination, fileOptions, jobFileOf, join, literal, type Plan, planJobs, type Selection, titleLabel, titleLabels } from "@/features/sources/plan";
import { useSourceProbe } from "@/features/sources/probe";
import { codecName } from "@/features/sources/streams";
import { TrackGroup, VideoPick } from "@/features/sources/TrackList";
import { jobsOf } from "../model/jobFile";
import { TEMPLATES } from "../model/templates";
import { appendIn } from "../model/yamlDoc";
import { replaceText, useBuilder } from "../store";
import { checkedOf, useValue } from "../useJobFile";

type Make = "one" | "tracks" | "files";

const MAKES = [
  { value: "one", label: "One HLS package", description: "One job packages the picked video, audio and subtitles; the source is read once" },
  { value: "tracks", label: "A job per track", description: "The package first, then one job per audio or subtitle track; each can fail or be retried alone" },
  { value: "files", label: "Separate files", description: "Each picked track as a file of its own: audio as it is, subtitles as .srt (PGS as .sup), video as .mkv" },
];

/**
 * Jobs from a source file (opened from the Sources page): the file as the server reads it, its
 * tracks to pick from, what to make of them and where. The jobs go into the builder's draft;
 * everything after (encoding settings, order, the dry run) is the builder's as usual.
 */
export function SourcePanel({ file, onClose }: { file: string; onClose(): void }) {
  const { source, error } = useSourceProbe(file);
  const name = file.split(/[\\/]/).at(-1) ?? file;
  const heading = source?.title ? titleLabel(source.title, stem(file)) : stem(file);
  return (
    <Card className="gap-0 py-0">
      <CardHeader className="border-b py-4">
        <CardTitle className="flex min-w-0 items-center gap-2 text-base">
          <FileVideo className="size-4 shrink-0 text-muted-foreground" />
          <span className="truncate">{heading}</span>
        </CardTitle>
        <CardDescription className="grid min-w-0 gap-2">
          <span className="truncate font-mono text-xs" title={file}>
            {name}
          </span>
          {source ? (
            <span className="flex flex-wrap gap-1.5">
              {facts(source).map((f) => (
                <Badge key={f} variant="outline" className="font-normal">
                  {f}
                </Badge>
              ))}
            </span>
          ) : (
            <span>{error ? "Cannot read this file" : "Reading its tracks…"}</span>
          )}
        </CardDescription>
        <CardAction>
          <Button variant="ghost" size="icon-sm" onClick={onClose} aria-label="Close the source">
            <X />
          </Button>
        </CardAction>
      </CardHeader>
      {error && (
        <CardContent className="py-4">
          <Alert variant="destructive">
            <AlertTitle>The server cannot read the tracks</AlertTitle>
            <AlertDescription className="whitespace-pre-line">{error}</AlertDescription>
          </Alert>
        </CardContent>
      )}
      {!source && !error && (
        <CardContent className="grid gap-2 py-4">
          <Skeleton className="h-8 w-64" />
          <Skeleton className="h-40 w-full" />
        </CardContent>
      )}
      {/* keyed: another file starts from its own tracks */}
      {source && <Picker key={source.file} source={source} onAdded={onClose} />}
    </Card>
  );
}

/** "H.264 1920×1080", "52m 53s", "2 audio", "36 subtitles": the file at a glance. */
function facts(source: SourceView): string[] {
  const count = (kind: string) => source.streams.filter((s) => s.kind === kind).length;
  const video = source.streams.find((s) => s.kind === "VIDEO");
  const audio = count("AUDIO");
  const subs = count("SUBTITLE");
  return [
    video ? `${codecName(video.codec)} ${video.width ?? "?"}×${video.height ?? "?"}` : "no video",
    source.durationMillis != null ? duration(source.durationMillis) : null,
    `${audio} audio`,
    `${subs} ${subs === 1 ? "subtitle" : "subtitles"}`,
  ].filter((f): f is string => f !== null);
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
  const draft = useDraft();

  // files can be made of image subtitles too (.sup); a package cannot take them
  const usable = (s: StreamView) => make === "files" || s.packageable;
  const label = jobs.length === 1 ? "1 job" : `${jobs.length} jobs`;

  return (
    <>
      <CardContent className="@container grid gap-6 py-5">
        <section aria-label="What to make" className="grid gap-1.5">
          <h3 className="text-sm font-medium">What to make</h3>
          <OptionCards label="What to make" columns={3} value={make} options={MAKES} onChange={(v) => setMake(v as Make)} />
        </section>

        <div className="grid gap-5">
          {videos.length > 0 && (
            <VideoPick streams={videos} value={video} keyOf={(s) => s.index} onChange={setVideo} none="No video" />
          )}
          {of("AUDIO").length > 0 && (
            <TrackGroup kind="AUDIO" streams={of("AUDIO")} picked={audio} keyOf={(s) => s.index} onChange={setAudio} />
          )}
          {of("SUBTITLE").length > 0 && (
            <TrackGroup
              kind="SUBTITLE"
              streams={of("SUBTITLE")}
              picked={subtitles}
              keyOf={(s) => s.index}
              onChange={setSubtitles}
              usable={usable}
              unusable={{ label: "image: files only", title: "Image subtitles (PGS, VobSub) would need OCR to become WebVTT: make Separate files of them instead" }}
            />
          )}
        </div>

        <Field>
          <FieldLabel htmlFor={folderId}>Output folder</FieldLabel>
          <Input id={folderId} className="font-mono text-xs" value={output.folder ?? ""} onChange={(e) => output.setFolder(e.target.value)} placeholder="Finding the title's folder…" />
          <FieldDescription className="flex flex-wrap items-center gap-1.5">
            {output.error ? (
              <span className="text-destructive">{output.error}</span>
            ) : output.view ? (
              <>
                <span className="min-w-0 break-all">The package goes to {output.view.packageFolder}</span>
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
      <CardFooter className="grid gap-3 border-t bg-muted/30 py-4">
        <p className="text-sm">
          {jobs.length ? (
            <>
              <span className="font-medium">Makes {label}:</span> <span className="text-muted-foreground">{jobs.map((j) => j.label).join(" · ")}</span>
            </>
          ) : (
            <span className="text-muted-foreground">Pick tracks to make jobs of.</span>
          )}
        </p>
        {draft.jobs > 0 ? (
          <div className="flex flex-wrap items-center gap-2">
            <span className="mr-auto text-xs text-muted-foreground">
              The draft already has {draft.jobs === 1 ? "1 job" : `${draft.jobs} jobs`} ({draft.names}).
            </span>
            <Button variant="outline" onClick={() => addJobs(plan as Plan, source, onAdded, "new")} disabled={blocked}
              title="Start a new draft with only these jobs; Undo brings the old one back">
              Replace the draft
            </Button>
            <Button onClick={() => addJobs(plan as Plan, source, onAdded, "append")} disabled={blocked} title="Keep the draft's jobs and add these after them">
              <Plus />
              Add {label} to the draft
            </Button>
          </div>
        ) : (
          <div className="flex justify-end">
            <Button onClick={() => addJobs(plan as Plan, source, onAdded, "new")} disabled={blocked}>
              <Plus />
              Create {label}
            </Button>
          </div>
        )}
      </CardFooter>
    </>
  );
}

/**
 * The jobs the draft holds, for the choice between adding to it and replacing it. A starter
 * template nobody changed counts as empty: replacing it loses nothing.
 */
function useDraft(): { jobs: number; names: string } {
  const text = useBuilder((s) => s.text);
  const jobs = jobsOf(useValue());
  if (jobs.length === 0 || TEMPLATES.some((t) => t.text === text)) return { jobs: 0, names: "" };
  const ids = jobs.map((j, i) => (typeof j.id === "string" && j.id ? j.id : `job ${i + 1}`));
  return { jobs: jobs.length, names: ids.length > 3 ? `${ids.slice(0, 3).join(", ")}, …` : ids.join(", ") };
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
