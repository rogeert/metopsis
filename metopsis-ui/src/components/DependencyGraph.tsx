// Custom component: shadcn has no graph. Built on @xyflow/react, styled with the shadcn tokens.
import { useMemo } from "react";
import { useNavigate } from "react-router";
import { Background, type Edge, Handle, MarkerType, type Node, type NodeProps, Position, ReactFlow } from "@xyflow/react";
import "@xyflow/react/dist/base.css";
import { JobStatusBadge } from "@/components/JobStatusBadge";
import type { JobView } from "@/api/types";
import { cn } from "@/lib/utils";

const COLUMN = 240;
const ROW = 72;

type JobNode = Node<{ job: JobView; current: boolean }, "job">;

function JobNodeView({ data }: NodeProps<JobNode>) {
  return (
    <div
      className={cn(
        "flex w-52 flex-col gap-1 rounded-md border bg-card px-3 py-2 text-card-foreground shadow-xs",
        data.current && "ring-2 ring-ring",
      )}
    >
      <Handle type="target" position={Position.Left} className="!size-1.5 !border-0 !bg-muted-foreground" />
      <span className="truncate text-xs font-medium" title={data.job.name}>
        {data.job.name}
      </span>
      <JobStatusBadge status={data.job.status} />
      <Handle type="source" position={Position.Right} className="!size-1.5 !border-0 !bg-muted-foreground" />
    </div>
  );
}

const nodeTypes = { job: JobNodeView };

/**
 * Layered layout, left to right: a job's column is the length of the longest dependency chain
 * leading to it, so every edge points right. Enough for job batches (tens of jobs); no layout
 * library needed.
 */
export function layers(jobs: readonly JobView[]): Map<string, number> {
  const byId = new Map(jobs.map((j) => [j.id, j]));
  const depth = new Map<string, number>();
  const visiting = new Set<string>();
  function visit(id: string): number {
    const known = depth.get(id);
    if (known !== undefined) return known;
    if (visiting.has(id)) return 0; // a cycle cannot be submitted; don't loop if one shows up anyway
    visiting.add(id);
    const deps = (byId.get(id)?.dependsOn ?? []).filter((d) => byId.has(d));
    const d = deps.length === 0 ? 0 : 1 + Math.max(...deps.map(visit));
    visiting.delete(id);
    depth.set(id, d);
    return d;
  }
  jobs.forEach((j) => visit(j.id));
  return depth;
}

/** The jobs of a batch and their dependencies; `currentId` is outlined, a click opens a job. */
export function DependencyGraph({ jobs, currentId }: { jobs: readonly JobView[]; currentId: string }) {
  const navigate = useNavigate();
  const { nodes, edges } = useMemo(() => {
    const depth = layers(jobs);
    const perColumn = new Map<number, number>();
    const sorted = [...jobs].sort((a, b) => a.name.localeCompare(b.name));
    const nodes: JobNode[] = sorted.map((job) => {
      const column = depth.get(job.id) ?? 0;
      const row = perColumn.get(column) ?? 0;
      perColumn.set(column, row + 1);
      return {
        id: job.id,
        type: "job",
        position: { x: column * COLUMN, y: row * ROW },
        data: { job, current: job.id === currentId },
        draggable: false,
        connectable: false,
      };
    });
    const ids = new Set(jobs.map((j) => j.id));
    const edges: Edge[] = jobs.flatMap((job) =>
      job.dependsOn
        .filter((dep) => ids.has(dep))
        .map((dep) => ({
          id: `${dep}->${job.id}`,
          source: dep,
          target: job.id,
          animated: job.status === "RUNNING",
          markerEnd: { type: MarkerType.ArrowClosed },
          style: { stroke: "var(--muted-foreground)" },
        })),
    );
    return { nodes, edges };
  }, [jobs, currentId]);

  return (
    <div className="h-80 rounded-md border bg-muted/30">
      <ReactFlow
        nodes={nodes}
        edges={edges}
        nodeTypes={nodeTypes}
        onNodeClick={(_, node) => navigate(`/jobs/${node.id}`)}
        fitView
        fitViewOptions={{ padding: 0.2, maxZoom: 1 }}
        proOptions={{ hideAttribution: true }}
        nodesConnectable={false}
      >
        <Background color="var(--border)" gap={16} />
      </ReactFlow>
    </div>
  );
}
