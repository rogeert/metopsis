import { ArrowLeft, Captions, FileAudio, FilePlus2, Film, Scissors, Send } from "lucide-react";
import { type RefObject, useEffect, useMemo, useRef, useState } from "react";
import { useNavigate } from "react-router";
import { toast } from "sonner";
import { api, describeError } from "@/api/client";
import type { LibraryView, SourceView } from "@/api/types";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { Spinner } from "@/components/ui/spinner";
import { replaceText } from "@/features/builder/store";
import { duration } from "@/lib/format";
import { jobsStore } from "@/store/jobs";
import { defaultSelection, type Destination, jobFileOf, type Plan, type PlannedJob, planJobs, type Selection, titleLabel, titleLabels } from "./plan";
import { PackageCard } from "./PackageCard";
import { bytes } from "./SourceBrowser";
import { codecName, StreamsCard } from "./StreamsCard";
import { initialDraft, TitleCard, type TitleDraft, titleOf, useDestination } from "./TitleCard";

/** A probed source: what it is, where it goes, its streams, and the batch made of them. */
export function SourceInspector({ library, root, path, onBack }: { library: LibraryView; root: string; path: string; onBack(): void }) {
  const [source, setSource] = useState<SourceView | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let current = true;
    setSource(null);
    setError(null);
    api
      .GET("/api/sources/{root}/probe", { params: { path: { root }, query: { path } } })
      .then(({ data, error: problem, response }) => {
        if (!current) return;
        if (data) setSource(data);
        else setError(describeError(problem, response));
      })
      .catch((e: unknown) => current && setError(e instanceof Error ? e.message : String(e)));
    return () => {
      current = false;
    };
  }, [root, path]);

  const name = path.split("/").at(-1) ?? path;
  return (
    <div className="mx-auto flex w-full max-w-4xl flex-col gap-4 p-4 md:p-6">
      <div className="flex min-w-0 items-start gap-2">
        <Button variant="ghost" size="icon" className="-ml-2 shrink-0 md:hidden" onClick={onBack} aria-label="Back to the folder">
          <ArrowLeft />
        </Button>
        <div className="grid min-w-0 gap-1">
          <h1 className="text-lg font-semibold tracking-tight break-all">{name}</h1>
          {source ? (
            <p className="text-sm text-muted-foreground">
              {[
                source.container,
                source.durationMillis != null ? duration(source.durationMillis) : null,
                bytes(source.sizeBytes),
                source.bitRate ? `${(source.bitRate / 1_000_000).toFixed(1)} Mb/s` : null,
                summary(source),
              ]
                .filter(Boolean)
                .join(" · ")}
            </p>
          ) : (
            !error && <Skeleton className="h-4 w-64" />
          )}
        </div>
      </div>
      {error && (
        <Alert variant="destructive">
          <AlertTitle>Cannot read this file</AlertTitle>
          <AlertDescription className="whitespace-pre-line">{error}</AlertDescription>
        </Alert>
      )}
      {!source && !error && (
        <>
          <Skeleton className="h-48 w-full" />
          <Skeleton className="h-72 w-full" />
        </>
      )}
      {/* keyed: a new file starts from its own guess and an empty selection */}
      {source && <Workbench key={source.file} source={source} library={library} />}
    </div>
  );
}

function summary(source: SourceView): string {
  const count = (kind: string) => source.streams.filter((s) => s.kind === kind).length;
  const parts = [];
  const video = source.streams.find((s) => s.kind === "VIDEO");
  if (video) parts.push(`${codecName(video.codec)} ${video.height ?? ""}p`.trim());
  if (count("AUDIO")) parts.push(`${count("AUDIO")} audio`);
  if (count("SUBTITLE")) parts.push(`${count("SUBTITLE")} subtitles`);
  return parts.join(", ");
}

function Workbench({ source, library }: { source: SourceView; library: LibraryView }) {
  const [draft, setDraft] = useState<TitleDraft>(() => initialDraft(source, library));
  const [selection, setSelection] = useState<Selection>(() => defaultSelection(source));
  const state = useDestination(draft);
  const plan = useMemo(() => (state.destination ? planJobs(source, state.destination, selection) : null), [source, state.destination, selection]);
  const batch = useBatch(source, draft, state.destination, plan);
  const card = useRef<HTMLDivElement>(null);
  const cardVisible = useVisible(card);
  return (
    <>
      <TitleCard source={source} library={library} draft={draft} onChange={setDraft} state={state} />
      <PackageCard
        source={source}
        choice={selection.package}
        packageExists={state.destination?.packageExists ?? false}
        onChange={(update) => setSelection((prev) => ({ ...prev, package: update(prev.package) }))}
      />
      <StreamsCard source={source} files={selection.files} onChange={(update) => setSelection((prev) => ({ ...prev, files: update(prev.files) }))} />
      <BatchCard ref={card} batch={batch} plan={plan} />
      {batch.jobs.length > 0 && !cardVisible && <BatchBar batch={batch} onReview={() => card.current?.scrollIntoView({ behavior: "smooth", block: "end" })} />}
    </>
  );
}

/** Whether the element is (at least partly) on screen. */
function useVisible(ref: RefObject<HTMLElement | null>): boolean {
  const [visible, setVisible] = useState(true);
  useEffect(() => {
    const el = ref.current;
    if (!el || typeof IntersectionObserver === "undefined") return;
    const observer = new IntersectionObserver(([entry]) => setVisible(entry.isIntersecting), { threshold: 0.15 });
    observer.observe(el);
    return () => observer.disconnect();
  }, [ref]);
  return visible;
}

type Batch = ReturnType<typeof useBatch>;

/** The batch the selection makes, and submitting it or opening it in the builder. */
function useBatch(source: SourceView, draft: TitleDraft, destination: Destination | null, plan: Plan | null) {
  const navigate = useNavigate();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const jobs = plan?.jobs ?? [];
  const blocked = !destination || !plan || jobs.length === 0 || plan.problems.length > 0;

  // a submit error describes the batch it was for
  useEffect(() => setError(null), [plan]);

  const text = () => {
    const title = titleOf(draft);
    const t = title && "title" in title ? title.title : null;
    const label = t ? titleLabel(t, draft.customName) : draft.customName.trim() || source.path;
    const now = new Date();
    const stamp = `${now.toLocaleDateString("sv")} ${now.toTimeString().slice(0, 5)}`;
    return jobFileOf(plan as Plan, { group: `${label} ${stamp}`, labels: titleLabels(t) });
  };

  const openInBuilder = () => {
    replaceText(text());
    navigate("/submit");
  };

  const submit = async () => {
    setBusy(true);
    setError(null);
    try {
      const { data, error: problem, response } = await api.POST("/api/jobs", {
        body: text() as never,
        bodySerializer: (body: unknown) => body as string,
        headers: { "Content-Type": "application/yaml" },
      });
      if (!data) {
        setError(describeError(problem, response));
        return;
      }
      jobsStore.getState().merge(data.jobs);
      data.warnings.forEach((w) => toast.warning(w));
      toast.success(`${jobs.length} ${jobs.length === 1 ? "job" : "jobs"} submitted`, { description: data.group ?? undefined });
      navigate(data.group ? `/jobs?view=board&group=${encodeURIComponent(data.group)}` : "/jobs?view=board");
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  return { jobs, blocked, busy, error, submit, openInBuilder, canOpen: !!destination && !!plan && jobs.length > 0 };
}

function SubmitButton({ batch }: { batch: Batch }) {
  return (
    <Button onClick={() => void batch.submit()} disabled={batch.blocked || batch.busy}>
      {batch.busy ? <Spinner /> : <Send />}
      {batch.jobs.length > 1 ? `Submit ${batch.jobs.length} jobs` : "Submit"}
    </Button>
  );
}

/** While the batch card is scrolled away: how many jobs, and the submit button. */
function BatchBar({ batch, onReview }: { batch: Batch; onReview(): void }) {
  return (
    <div className="sticky bottom-3 z-10 flex items-center gap-3 rounded-lg border bg-background/95 px-4 py-2.5 shadow-lg backdrop-blur supports-[backdrop-filter]:bg-background/80">
      <span className="min-w-0 flex-1 truncate text-sm">
        <span className="font-medium">{batch.jobs.length} {batch.jobs.length === 1 ? "job" : "jobs"}</span>
        <span className="text-muted-foreground"> · {batch.blocked ? "see the batch below" : "ready"}</span>
      </span>
      <Button variant="ghost" size="sm" onClick={onReview}>
        Review
      </Button>
      <SubmitButton batch={batch} />
    </div>
  );
}

const JOB_ICONS = { package: Film, audio: FileAudio, subtitles: Captions, file: Scissors } as const;

function BatchCard({ ref, batch, plan }: { ref: RefObject<HTMLDivElement | null>; batch: Batch; plan: Plan | null }) {
  const { jobs, error } = batch;
  return (
    <Card ref={ref}>
      <CardHeader>
        <CardTitle>
          {jobs.length === 0 ? "Nothing chosen yet" : `${jobs.length} ${jobs.length === 1 ? "job" : "jobs"}`}
        </CardTitle>
        <CardDescription>
          {jobs.length === 0
            ? "Turn on packaging and pick its tracks, or extract streams to files."
            : "Each runs on its own: one can fail or be retried without the others. Track jobs start once the package is written."}
        </CardDescription>
      </CardHeader>
      {(jobs.length > 0 || plan?.problems.length || plan?.warnings.length || error) && (
        <CardContent className="grid gap-3">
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
          {jobs.length > 0 && (
            <ul className="grid gap-1.5" aria-label="Jobs to submit">
              {jobs.map((j) => (
                <JobRow key={j.id} job={j} />
              ))}
            </ul>
          )}
          {error && (
            <Alert variant="destructive">
              <AlertTitle>The server refused the batch</AlertTitle>
              <AlertDescription className="whitespace-pre-line">{error}</AlertDescription>
            </Alert>
          )}
        </CardContent>
      )}
      <CardFooter className="flex flex-wrap justify-end gap-2">
        <Button variant="outline" onClick={batch.openInBuilder} disabled={!batch.canOpen} title="Review, tune (ladder, codec, hardware) and dry-run in the job builder">
          <FilePlus2 />
          Open in builder
        </Button>
        <SubmitButton batch={batch} />
      </CardFooter>
    </Card>
  );
}

function JobRow({ job }: { job: PlannedJob }) {
  const Icon = JOB_ICONS[job.kind];
  return (
    <li className="flex min-w-0 items-start gap-2.5 rounded-md border px-3 py-2 text-sm">
      <Icon className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
      <div className="grid min-w-0 gap-0.5">
        <span className="font-medium">{job.label}</span>
        <span className="truncate font-mono text-xs text-muted-foreground" title={job.output}>
          {job.output}
        </span>
      </div>
      {job.dependsOn?.length ? <span className="ml-auto shrink-0 text-xs text-muted-foreground">after {job.dependsOn.join(", ")}</span> : null}
    </li>
  );
}
