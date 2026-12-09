// Custom component: shadcn has no graph. Jobs of a batch as a live graph (@xyflow/react via
// FlowCanvas), styled with the shadcn tokens: status, progress and pool on each node, updated from
// the jobs store (SSE), and the arrows into a running job animated.
import { type Edge, Handle, MarkerType, type Node, type NodeProps, Position } from "@xyflow/react";
import { AudioLines, Captions, Cog, Film, Images, ListTree, type LucideIcon, Scissors, Terminal } from "lucide-react";
import { useMemo } from "react";
import { useNavigate } from "react-router";
import { type JobState, type JobView, scheduledFor } from "@/api/types";
import { JobStatusBadge } from "@/components/JobStatusBadge";
import { Progress } from "@/components/ui/progress";
import { runTime } from "@/lib/format";
import { useNow } from "@/lib/useNow";
import { cn } from "@/lib/utils";
import { FlowCanvas } from "./FlowCanvas";
import { layeredPositions } from "./layout";

const COLUMN = 250;
const ROW = 92;

/** The left edge of a node, by state: the same tokens as the status badges. */
const STRIPE: Record<JobState, string> = {
  WAITING: "border-l-muted-foreground/40",
  QUEUED: "border-l-muted-foreground",
  RUNNING: "border-l-chart-2",
  SUCCEEDED: "border-l-success",
  FAILED: "border-l-destructive",
  CANCELLED: "border-l-warning",
  SKIPPED: "border-l-muted-foreground/40",
};

/** The step of an HLS job (`video-720p`, `master`), else the job's own name. */
export function stepOf(job: JobView): string {
  return job.labels.step ?? job.name.split(" · ").at(-1) ?? job.name;
}

/** The job of the job file a step belongs to (`stream` of `stream/video-720p`), if any. */
export function fileJobOf(job: JobView): string | undefined {
  const key = job.labels.job;
  return key?.includes("/") ? key.slice(0, key.indexOf("/")) : undefined;
}

/** An icon for what a job does: HLS steps by their id, other jobs by their task type. */
export function iconOf(job: JobView): LucideIcon {
  const step = job.labels.step ?? "";
  if (step.startsWith("video-")) return Film;
  if (step.startsWith("audio-")) return AudioLines;
  if (step.startsWith("subtitle-")) return Captions;
  if (step === "master" || step.startsWith("playlist-")) return ListTree;
  // the job file's task type: an extract runs as an FFmpeg task, but is not a raw command
  if (job.labels.type === "extract") return Scissors;
  if (job.task.type === "thumbnails" || job.labels.type === "thumbnails") return Images;
  if (job.task.type === "ffmpeg") return Terminal;
  return Cog;
}

type LiveJobNode = Node<{ job: JobView; current: boolean }, "job">;

function RunningFor({ job }: { job: JobView }) {
  const now = useNow(1000);
  return <span className="num font-mono">{runTime(job.startedAt, job.finishedAt, now)}</span>;
}

function LiveJobNodeView({ data: { job, current } }: NodeProps<LiveJobNode>) {
  const Icon = iconOf(job);
  const fileJob = fileJobOf(job);
  const percent = job.progress?.percent;
  return (
    <div
      className={cn(
        "grid w-56 gap-1.5 rounded-lg border border-l-4 bg-card px-3 py-2 text-card-foreground shadow-xs transition-colors hover:border-ring",
        STRIPE[job.status],
        current && "ring-2 ring-ring",
      )}
      title={job.error ?? job.name}
    >
      <Handle type="target" position={Position.Left} isConnectable={false} />
      <span className="flex items-center gap-1.5">
        <Icon className="size-3.5 shrink-0 text-muted-foreground" />
        <span className="truncate font-mono text-xs font-medium">{stepOf(job)}</span>
        {fileJob && <span className="ml-auto truncate rounded bg-muted px-1 font-mono text-[10px] text-muted-foreground">{fileJob}</span>}
      </span>
      <span className="flex items-center gap-1.5 text-[11px] text-muted-foreground">
        <JobStatusBadge status={job.status} scheduled={scheduledFor(job)} className="h-4 px-1 text-[10px]" />
        <span className="truncate font-mono" title={`Pool ${job.pool}`}>
          {job.pool}
        </span>
        {job.status === "RUNNING" && (
          <span className="ml-auto">
            <RunningFor job={job} />
          </span>
        )}
        {job.attempt > 1 && (
          <span className="ml-auto font-mono" title="Attempt">
            try {job.attempt}/{job.maxAttempts}
          </span>
        )}
      </span>
      {job.status === "RUNNING" &&
        (percent == null ? (
          <span className="truncate text-[10.5px] text-muted-foreground">{job.progress?.detail ?? "running"}</span>
        ) : (
          <span className="flex items-center gap-2">
            <Progress value={percent} className="h-1" aria-label={`${stepOf(job)} progress`} />
            <span className="num w-8 text-right font-mono text-[10.5px]">{percent.toFixed(0)}%</span>
          </span>
        ))}
      <Handle type="source" position={Position.Right} isConnectable={false} />
    </div>
  );
}

const nodeTypes = { job: LiveJobNodeView };

/** Nodes and edges of a batch; exported for tests. */
export function jobGraphOf(jobs: readonly JobView[], currentId?: string) {
  const sorted = [...jobs].sort(
    (a, b) => (fileJobOf(a) ?? "").localeCompare(fileJobOf(b) ?? "") || a.createdAt.localeCompare(b.createdAt) || a.name.localeCompare(b.name),
  );
  const positions = layeredPositions(sorted, { column: COLUMN, row: ROW });
  const nodes: LiveJobNode[] = sorted.map((job) => ({
    id: job.id,
    type: "job",
    position: positions.get(job.id) ?? { x: 0, y: 0 },
    data: { job, current: job.id === currentId },
  }));
  const byId = new Map(jobs.map((j) => [j.id, j]));
  const edges: Edge[] = jobs.flatMap((job) =>
    job.dependsOn
      .filter((dep) => byId.has(dep))
      .map((dep) => ({
        id: `${dep}->${job.id}`,
        source: dep,
        target: job.id,
        animated: job.status === "RUNNING",
        className: job.status === "RUNNING" ? "running" : undefined,
        markerEnd: { type: MarkerType.ArrowClosed, width: 14, height: 14 },
        style: byId.get(dep)?.status === "FAILED" ? { stroke: "var(--destructive)" } : undefined,
      })),
  );
  const rows = Math.max(1, ...[...positions.values()].map((p) => Math.round(p.y / ROW) + 1));
  // tall enough to read a big batch without zooming; the board's only batch fills the page instead
  return { nodes, edges, height: Math.min(720, Math.max(220, rows * ROW + 60)) };
}

/**
 * The jobs of a batch and their dependencies, live; `currentId` is outlined, a click opens a job.
 * Sized to its rows, or, with `fill`, to the box it is given (the board's only batch).
 */
export function JobGraph({ jobs, currentId, className, fill }: { jobs: readonly JobView[]; currentId?: string; className?: string; fill?: boolean }) {
  const navigate = useNavigate();
  const { nodes, edges, height } = useMemo(() => jobGraphOf(jobs, currentId), [jobs, currentId]);
  return (
    <FlowCanvas
      aria-label="Jobs and their dependencies"
      className={cn("w-full", className)}
      style={fill ? undefined : { height }}
      nodes={nodes}
      edges={edges}
      nodeTypes={nodeTypes}
      onNodeClick={(_, node) => navigate(`/jobs/${node.id}`)}
    />
  );
}
