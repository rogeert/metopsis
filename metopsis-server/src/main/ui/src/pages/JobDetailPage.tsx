import { useEffect, useMemo, useRef, useState } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { MonitorPlay, RotateCcw, XCircle } from "lucide-react";
import { toast } from "sonner";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Progress } from "@/components/ui/progress";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Skeleton } from "@/components/ui/skeleton";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { JobGraph } from "@/components/graph/JobGraph";
import { Page } from "@/components/page";
import { JobStatusBadge } from "@/components/JobStatusBadge";
import { api, unwrap } from "@/api/client";
import { LogLine } from "./LogLine";
import { isTerminal, type JobView, type LogLineView, scheduledFor } from "@/api/types";
import { dateTime, runTime } from "@/lib/format";
import { useNow } from "@/lib/useNow";
import { usePolling } from "@/lib/usePolling";
import { cn } from "@/lib/utils";
import { jobsStore, useJobs } from "@/store/jobs";

const LOG_POLL_MS = 2000;
const LOG_KEEP = 5000;

/** The job from the store; fetched once if it is older than the snapshot the store holds. */
function useJob(id: string): { job: JobView | undefined; missing: boolean } {
  const job = useJobs((s) => s.jobs[id]);
  const [missing, setMissing] = useState(false);
  useEffect(() => {
    if (job) return;
    let current = true;
    setMissing(false);
    void api.GET("/api/jobs/{id}", { params: { path: { id } } }).then(({ data, response }) => {
      if (!current) return;
      if (data) jobsStore.getState().merge([data]);
      else if (response.status === 404) setMissing(true);
    });
    return () => {
      current = false;
    };
  }, [id, job]);
  return { job, missing };
}

/** Keyed by job id by the caller, so a different job starts from an empty log. */
function JobLog({ job }: { job: JobView }) {
  const [lines, setLines] = useState<LogLineView[]>([]);
  const after = useRef(0);
  const bottom = useRef<HTMLDivElement>(null);
  const finished = isTerminal(job.status);
  const [finalRead, setFinalRead] = useState(false);

  // the log has no stream: poll while the job runs (and the tab is visible), once more after
  usePolling(
    async () => {
      const result = await api.GET("/api/jobs/{id}/log", { params: { path: { id: job.id }, query: { after: after.current } } });
      const more = unwrap(result);
      if (more.length > 0) {
        after.current = more[more.length - 1].sequence;
        setLines((old) => [...old, ...more].slice(-LOG_KEEP));
      }
      if (finished) setFinalRead(true);
    },
    LOG_POLL_MS,
    !finalRead,
  );

  useEffect(() => {
    bottom.current?.scrollIntoView({ block: "end" });
  }, [lines.length]);

  return (
    <ScrollArea className="h-96 rounded-md border bg-muted/30">
      <pre className="p-3 font-mono text-xs leading-5">
        {lines.length === 0 && <span className="text-muted-foreground">No log lines yet.</span>}
        {lines.map((line) => (
          <LogLine key={line.sequence} line={line} />
        ))}
        <div ref={bottom} />
      </pre>
    </ScrollArea>
  );
}

function Field({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex flex-col gap-0.5">
      <dt className="text-xs text-muted-foreground">{label}</dt>
      <dd className="text-sm">{children}</dd>
    </div>
  );
}

export function JobDetailPage() {
  const { id = "" } = useParams();
  const navigate = useNavigate();
  const { job, missing } = useJob(id);
  const all = useJobs((s) => s.jobs);
  const now = useNow();
  const [busy, setBusy] = useState(false);

  const batch = useMemo(() => {
    if (!job) return [];
    if (job.group) return Object.values(all).filter((j) => j.group === job.group);
    const related = new Set([job.id, ...job.dependsOn]);
    return Object.values(all).filter((j) => related.has(j.id) || j.dependsOn.includes(job.id));
  }, [all, job]);

  if (missing) {
    return (
      <Page>
        <Page.Header crumbs={[{ label: "Jobs", to: "/jobs" }, { label: "Not found" }]} />
        <Page.Body>
          <Alert>
            <AlertTitle>No such job</AlertTitle>
            <AlertDescription>
              The server does not know job {id}. <Link to="/jobs" className="underline">Back to the jobs</Link>
            </AlertDescription>
          </Alert>
        </Page.Body>
      </Page>
    );
  }
  if (!job) {
    return (
      <Page>
        <Page.Header crumbs={[{ label: "Jobs", to: "/jobs" }, { label: "…" }]} />
        <Page.Body>
          <Skeleton className="h-8 w-80" />
          <Skeleton className="h-40 w-full" />
        </Page.Body>
      </Page>
    );
  }

  async function act(action: "cancel" | "retry") {
    setBusy(true);
    try {
      const result =
        action === "cancel"
          ? unwrap(await api.POST("/api/jobs/{id}/cancel", { params: { path: { id } } }))
          : unwrap(await api.POST("/api/jobs/{id}/retry", { params: { path: { id } } }));
      jobsStore.getState().merge([result]);
      if (action === "retry") {
        toast.success("Retry submitted");
        navigate(`/jobs/${result.id}`);
      } else {
        toast.success("Cancellation requested");
      }
    } catch (error) {
      toast.error(error instanceof Error ? error.message : String(error));
    } finally {
      setBusy(false);
    }
  }

  const terminal = isTerminal(job.status);
  const percent = job.progress?.percent;
  const args = job.task.payload["arguments"] as unknown;
  // the job that writes or updates an HLS package's master playlist: its package can be played
  const master = job.status === "SUCCEEDED" && (job.task.type === "write-master" || job.task.type === "update-master") ? job.task.payload["master"] : undefined;

  const crumbs = [
    { label: "Jobs", to: "/jobs" },
    ...(job.group ? [{ label: job.group, to: `/jobs?group=${encodeURIComponent(job.group)}` }] : []),
    { label: job.name },
  ];
  return (
    <Page>
      <Page.Header crumbs={crumbs}>
        <Page.Actions>
          {typeof master === "string" && (
            <Button variant="outline" size="sm" onClick={() => void navigate(`/playback?master=${encodeURIComponent(master)}`)}>
              <MonitorPlay />
              Play
            </Button>
          )}
          {!terminal && (
            <Button variant="outline" size="sm" disabled={busy} onClick={() => void act("cancel")}>
              <XCircle />
              Cancel
            </Button>
          )}
          {terminal && (
            <Button variant="outline" size="sm" disabled={busy} onClick={() => void act("retry")}>
              <RotateCcw />
              Retry
            </Button>
          )}
        </Page.Actions>
      </Page.Header>
      <Page.Body>
        <Page.Intro
          title={
            <span className="flex flex-wrap items-center gap-3">
              {job.name}
              <JobStatusBadge status={job.status} scheduled={scheduledFor(job)} />
            </span>
          }
          description={<span className="font-mono text-xs">{job.id}</span>}
        />

        {job.status === "RUNNING" && (
          <div className="flex items-center gap-3">
            <Progress value={percent ?? 0} className={cn("h-2 flex-1", percent == null && "animate-pulse")} />
            <span className="w-48 text-right font-mono text-xs text-muted-foreground">
              {percent != null && `${percent.toFixed(1)}%`} {job.progress?.detail}
            </span>
          </div>
        )}

        {job.error && (
          <Alert variant="destructive">
            <AlertTitle>Failed</AlertTitle>
            <AlertDescription className="font-mono text-xs whitespace-pre-wrap">{job.error}</AlertDescription>
          </Alert>
        )}

        <Card>
          <CardContent>
            <dl className="grid grid-cols-2 gap-4 md:grid-cols-4">
              <Field label="Group">{job.group ?? "—"}</Field>
              <Field label="Pool">
                <span className="font-mono">{job.pool}</span>
              </Field>
              <Field label="Priority">{job.priority}</Field>
              <Field label="Attempt">
                {job.attempt} of {job.maxAttempts}
              </Field>
              <Field label="Created">{dateTime(job.createdAt)}</Field>
              <Field label="Started">{dateTime(job.startedAt)}</Field>
              <Field label="Finished">{dateTime(job.finishedAt)}</Field>
              <Field label="Run time">{runTime(job.startedAt, job.finishedAt, now) || "—"}</Field>
              {job.notBefore && <Field label="Not before">{dateTime(job.notBefore)}</Field>}
              <Field label="Task">{job.task.type}</Field>
              <Field label="Id">
                <span className="font-mono text-xs">{job.id}</span>
              </Field>
            </dl>
            {Object.keys(job.labels).length > 0 && (
              <div className="mt-4 flex flex-wrap gap-1">
                {Object.entries(job.labels).map(([k, v]) => (
                  <Badge key={k} variant="secondary" className="font-mono">
                    {k}={v}
                  </Badge>
                ))}
              </div>
            )}
          </CardContent>
        </Card>

        <Tabs defaultValue="log">
          <TabsList>
            <TabsTrigger value="log">Log</TabsTrigger>
            <TabsTrigger value="graph">Dependencies</TabsTrigger>
            <TabsTrigger value="task">Task</TabsTrigger>
          </TabsList>
          <TabsContent value="log">
            <JobLog key={job.id} job={job} />
          </TabsContent>
          <TabsContent value="graph">
            {batch.length > 1 ? (
              <JobGraph jobs={batch} currentId={job.id} />
            ) : (
              <p className="p-4 text-sm text-muted-foreground">This job has no dependencies.</p>
            )}
          </TabsContent>
          <TabsContent value="task">
            <Card>
              <CardHeader>
                <CardTitle className="text-sm">{job.task.type}</CardTitle>
              </CardHeader>
              <CardContent>
                {Array.isArray(args) && (
                  <pre className="mb-3 rounded-md bg-muted p-3 font-mono text-xs whitespace-pre-wrap break-all">
                    ffmpeg {args.map(String).join(" ")}
                  </pre>
                )}
                <pre className="font-mono text-xs whitespace-pre-wrap break-all text-muted-foreground">
                  {JSON.stringify(job.task.payload, null, 2)}
                </pre>
              </CardContent>
            </Card>
          </TabsContent>
        </Tabs>
      </Page.Body>
    </Page>
  );
}
