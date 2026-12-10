import { CircleCheck, Layers, XCircle } from "lucide-react";
import { useMemo, useState } from "react";
import { Link } from "react-router";
import { isTerminal, JOB_STATES, type JobState, type JobView } from "@/api/types";
import { JobGraph } from "@/components/graph/JobGraph";
import { JobStatusBadge } from "@/components/JobStatusBadge";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
  AlertDialogTrigger,
} from "@/components/ui/alert-dialog";
import { Button } from "@/components/ui/button";
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, EmptyDescription, EmptyHeader, EmptyMedia, EmptyTitle } from "@/components/ui/empty";
import { Label } from "@/components/ui/label";
import { Progress } from "@/components/ui/progress";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Switch } from "@/components/ui/switch";
import { timeAgo } from "@/lib/format";
import { useNow } from "@/lib/useNow";
import { cn } from "@/lib/utils";
import { cancelGroup } from "./jobActions";

/** A batch finished this recently stays on the board, so its end is seen. */
const RECENT_MS = 10 * 60_000;
const PAGE = 12;

export interface Batch {
  key: string;
  /** The group, or null for jobs submitted without one (a batch is then their dependency chain). */
  group: string | null;
  jobs: JobView[];
  counts: Partial<Record<JobState, number>>;
  active: boolean;
  /** The latest change of any of its jobs. */
  updatedAt: string;
}

/**
 * The jobs as batches: a group, or for jobs without one, the jobs linked by dependencies. Active
 * batches (a job not finished) first, the most recently changed first.
 */
export function batchesOf(jobs: readonly JobView[]): Batch[] {
  const parent = new Map<string, string>();
  const find = (id: string): string => {
    let root = id;
    while (parent.get(root) !== root && parent.has(root)) root = parent.get(root)!;
    return root;
  };
  const byId = new Map(jobs.map((j) => [j.id, j]));
  for (const j of jobs) parent.set(j.id, j.id);
  for (const j of jobs) {
    if (j.group) continue;
    for (const d of j.dependsOn) if (byId.has(d) && !byId.get(d)!.group) parent.set(find(j.id), find(d));
  }
  const batches = new Map<string, JobView[]>();
  for (const j of jobs) {
    const key = j.group ? `group:${j.group}` : `chain:${find(j.id)}`;
    batches.set(key, [...(batches.get(key) ?? []), j]);
  }
  return [...batches.entries()]
    .map(([key, members]) => {
      const counts: Batch["counts"] = {};
      for (const j of members) counts[j.status] = (counts[j.status] ?? 0) + 1;
      return {
        key,
        group: members[0].group,
        jobs: members,
        counts,
        active: members.some((j) => !isTerminal(j.status)),
        updatedAt: members.reduce((latest, j) => (j.updatedAt > latest ? j.updatedAt : latest), members[0].updatedAt),
      };
    })
    .sort((a, b) => Number(b.active) - Number(a.active) || b.updatedAt.localeCompare(a.updatedAt));
}

/** Live batches as graphs: what runs now, what waits for it, and where a failure stopped a batch. */
export function JobsBoard({ jobs }: { jobs: readonly JobView[] }) {
  const now = useNow(30_000);
  const [showFinished, setShowFinished] = useState(false);
  const [limit, setLimit] = useState(PAGE);
  const all = useMemo(() => batchesOf(jobs), [jobs]);
  const shown = all.filter((b) => showFinished || b.active || now - Date.parse(b.updatedAt) < RECENT_MS);
  const hidden = all.length - shown.length;
  const page = shown.slice(0, limit);
  // one batch takes the whole page; several share it, each tall enough to read, and scroll
  const alone = page.length === 1 && shown.length === 1;
  return (
    <div className="flex min-h-0 flex-1 flex-col gap-4">
      <div className="flex shrink-0 flex-wrap items-center gap-3 text-sm text-muted-foreground">
        <span>
          {all.filter((b) => b.active).length} running · {all.length} {all.length === 1 ? "batch" : "batches"}
        </span>
        <div className="ml-auto flex items-center gap-2">
          <Switch id="board-finished" checked={showFinished} onCheckedChange={setShowFinished} />
          <Label htmlFor="board-finished" className="font-normal">
            Show finished batches{hidden > 0 && !showFinished ? ` (${hidden})` : ""}
          </Label>
        </div>
      </div>
      {shown.length === 0 ? (
        <Empty className="border border-dashed">
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <CircleCheck />
            </EmptyMedia>
            <EmptyTitle>Nothing running</EmptyTitle>
            <EmptyDescription>
              Batches show here while they run and for ten minutes after. <Link to="/submit" className="underline">Build a job file</Link> to start one.
            </EmptyDescription>
          </EmptyHeader>
        </Empty>
      ) : alone ? (
        <BatchCard batch={page[0]} fill />
      ) : (
        <ScrollArea className="min-h-0 flex-1 [&_[data-slot=scroll-area-viewport]>div]:!block">
          <div className="grid gap-4 pb-2">
            {page.map((b) => (
              <BatchCard key={b.key} batch={b} />
            ))}
            {shown.length > limit && (
              <Button variant="outline" className="justify-self-center" onClick={() => setLimit((l) => l + PAGE)}>
                Show {Math.min(PAGE, shown.length - limit)} more
              </Button>
            )}
          </div>
        </ScrollArea>
      )}
    </div>
  );
}

function BatchCard({ batch, fill = false }: { batch: Batch; fill?: boolean }) {
  const total = batch.jobs.length;
  const done = (batch.counts.SUCCEEDED ?? 0) + (batch.counts.SKIPPED ?? 0);
  const failed = batch.counts.FAILED ?? 0;
  const title = batch.group ?? (total === 1 ? batch.jobs[0].name : `${batch.jobs[0].name} and ${total - 1} more`);
  const started = batch.jobs.reduce<string | null>((first, j) => (j.startedAt && (!first || j.startedAt < first) ? j.startedAt : first), null);
  return (
    <Card className={cn("gap-3 py-4", fill && "min-h-0 flex-1")}>
      <CardHeader className="px-4">
        <CardTitle className="flex min-w-0 items-center gap-2 text-sm">
          <Layers className="size-4 shrink-0 text-muted-foreground" />
          {batch.group ? (
            <Link to={`/jobs?group=${encodeURIComponent(batch.group)}`} className="truncate hover:underline">
              {title}
            </Link>
          ) : (
            <span className="truncate">{title}</span>
          )}
        </CardTitle>
        <CardDescription className="flex flex-wrap items-center gap-1.5">
          {JOB_STATES.filter((s) => batch.counts[s]).map((s) => (
            <span key={s} className="inline-flex items-center gap-1">
              <JobStatusBadge status={s} />
              <span className="num font-mono text-xs">{batch.counts[s]}</span>
            </span>
          ))}
          <span className="text-xs">{started ? `· started ${timeAgo(started)}` : "· not started"}</span>
        </CardDescription>
        {batch.active && batch.group && (
          <CardAction>
            <CancelGroup group={batch.group} />
          </CardAction>
        )}
      </CardHeader>
      <CardContent className={cn("grid gap-3 px-4", fill && "min-h-0 flex-1 grid-rows-[auto_minmax(20rem,1fr)]")}>
        <div className="flex items-center gap-3">
          <Progress value={(done / total) * 100} className="h-1.5" aria-label={`${title}: ${done} of ${total} done`} />
          <span className="num shrink-0 font-mono text-xs text-muted-foreground">
            {done}/{total}
            {failed > 0 && <span className="text-destructive"> · {failed} failed</span>}
          </span>
        </div>
        <JobGraph jobs={batch.jobs} fill={fill} className={fill ? "h-full" : undefined} />
      </CardContent>
    </Card>
  );
}

function CancelGroup({ group }: { group: string }) {
  return (
    <AlertDialog>
      <AlertDialogTrigger asChild>
        <Button variant="outline" size="sm">
          <XCircle />
          Cancel
        </Button>
      </AlertDialogTrigger>
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle>Cancel every job of {group}?</AlertDialogTitle>
          <AlertDialogDescription>Running jobs are stopped and waiting ones will not start. Finished jobs keep their results.</AlertDialogDescription>
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel>Keep running</AlertDialogCancel>
          <AlertDialogAction onClick={() => void cancelGroup(group)}>Cancel group</AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  );
}
