// Custom component: shadcn has no graph. The jobs of the file as a pipeline (@xyflow/react via
// FlowCanvas), styled with the shadcn tokens: a node per job, an arrow per dependsOn. Connecting
// two jobs adds a dependsOn and removing a link deletes it, through the same YAML edits as the
// forms (comments kept, undo works).
import {
  BaseEdge,
  type Edge,
  EdgeLabelRenderer,
  type EdgeProps,
  getBezierPath,
  Handle,
  MarkerType,
  type Node,
  type NodeProps,
  Position,
} from "@xyflow/react";
import { CircleAlert, TriangleAlert, X } from "lucide-react";
import { useMemo } from "react";
import { FlowCanvas } from "@/components/graph/FlowCanvas";
import { layeredPositions, wouldCycle } from "@/components/graph/layout";
import { cn } from "@/lib/utils";
import { addDependency, removeDependency } from "./actions";
import { KIND_ICONS } from "./kinds";
import { dependsOnOf, folderKey, JOB_KINDS, type JobKind, jobsOf, type Json, kindOf, taskOf, TRACK_TYPES, taskTypeOf } from "./model/jobFile";
import { jobIndexOf } from "./model/problems";
import { useBuilder } from "./store";
import { useChecked, useValue } from "./useJobFile";

const COLUMN = 260;
const ROW = 84;

interface JobNodeData extends Record<string, unknown> {
  index: number;
  id: string;
  kind: JobKind | undefined;
  detail: string;
  errors: number;
  warnings: number;
  selected: boolean;
}

type JobNode = Node<JobNodeData, "job">;
type DependencyEdge = Edge<{ removable: boolean }, "dependency">;

/** The last part of a path, for a node: `${out}/movie` → movie. */
function lastPart(text: unknown): string {
  if (typeof text !== "string") return "";
  const parts = text.replace(/[\\/]+$/, "").split(/[\\/]/);
  return parts.at(-1) ?? "";
}

/** One line under a job's id: what it reads, or where it adds its tracks. */
export function detailOf(job: Json): string {
  const task = taskOf(job);
  const type = taskTypeOf(job);
  if (type === "ffmpeg") return Array.isArray(task.args) ? `${task.args.length} arguments` : "";
  if (type && TRACK_TYPES.includes(type)) return `${lastPart(task.input) || "?"} → ${lastPart(task.output) || "?"}`;
  return `${lastPart(task.input) || "?"} → ${lastPart(task.output) || "?"}/`;
}

function JobNodeView({ data }: NodeProps<JobNode>) {
  const Icon = data.kind ? KIND_ICONS[data.kind] : CircleAlert;
  const label = JOB_KINDS.find((k) => k.value === data.kind)?.label ?? "Unknown task";
  return (
    <div
      className={cn(
        "flex w-56 items-start gap-2.5 rounded-lg border bg-card px-3 py-2 text-card-foreground shadow-xs transition-colors hover:border-ring",
        data.selected && "border-primary ring-2 ring-ring/40",
        data.errors > 0 && "border-destructive/60",
      )}
    >
      <Handle type="target" position={Position.Left} />
      <span className="mt-0.5 flex size-7 shrink-0 items-center justify-center rounded-md bg-muted text-muted-foreground">
        <Icon className="size-4" />
      </span>
      <span className="grid min-w-0 flex-1 gap-0.5">
        <span className="flex items-center gap-1.5">
          <span className="truncate font-mono text-xs font-medium">{data.id || `job ${data.index + 1}`}</span>
          {data.errors > 0 ? (
            <span className="ml-auto inline-flex items-center gap-0.5 text-[11px] text-destructive" title={`${data.errors} errors`}>
              <CircleAlert className="size-3" />
              {data.errors}
            </span>
          ) : data.warnings > 0 ? (
            <span className="ml-auto inline-flex items-center gap-0.5 text-[11px] text-warning" title={`${data.warnings} warnings`}>
              <TriangleAlert className="size-3" />
              {data.warnings}
            </span>
          ) : null}
        </span>
        <span className="truncate text-[11px] text-muted-foreground">{label}</span>
        <span className="truncate font-mono text-[10.5px] text-muted-foreground/80" title={data.detail}>
          {data.detail}
        </span>
      </span>
      <Handle type="source" position={Position.Right} />
    </div>
  );
}

/** A dependsOn arrow; selected, it shows a button that removes the dependency. */
function DependencyEdgeView({ id, source, target, sourceX, sourceY, targetX, targetY, sourcePosition, targetPosition, markerEnd, style, selected, data }: EdgeProps<DependencyEdge>) {
  const [path, labelX, labelY] = getBezierPath({ sourceX, sourceY, sourcePosition, targetX, targetY, targetPosition });
  return (
    <>
      <BaseEdge id={id} path={path} markerEnd={markerEnd} style={style} interactionWidth={16} />
      {selected && data?.removable && (
        <EdgeLabelRenderer>
          <button
            type="button"
            className="nodrag nopan pointer-events-auto absolute flex size-5 items-center justify-center rounded-full border bg-background text-muted-foreground shadow-xs hover:text-destructive"
            style={{ transform: `translate(-50%, -50%) translate(${labelX}px, ${labelY}px)` }}
            aria-label={`${target} no longer waits for ${source}`}
            title={`${target} no longer waits for ${source}`}
            onClick={() => removeDependency(source, target)}
          >
            <X className="size-3" />
          </button>
        </EdgeLabelRenderer>
      )}
    </>
  );
}

const nodeTypes = { job: JobNodeView };
const edgeTypes = { dependency: DependencyEdgeView };

/** Nodes and edges of the file; exported for tests. */
export function pipelineOf(jobs: readonly Json[], selected: number, errors: Map<number, number>, warnings: Map<number, number>) {
  const ids = jobs.map((j, i) => (typeof j.id === "string" && j.id ? j.id : `#${i + 1}`));
  const items = jobs.map((j, i) => ({ id: ids[i], dependsOn: dependsOnOf(j) }));
  // a track job sits right of the job writing its package, whether it waits for it or not
  const writers = new Map<string, string>();
  jobs.forEach((job, i) => {
    const out = folderKey(taskOf(job).output);
    if (taskTypeOf(job) === "hls" && out) writers.set(out, ids[i]);
  });
  const packageOf = (job: Json, i: number): string | undefined => {
    const type = taskTypeOf(job);
    const writer = writers.get(folderKey(taskOf(job).output) ?? "");
    return type && TRACK_TYPES.includes(type) && writer && writer !== ids[i] && !wouldCycle(items, writer, ids[i]) ? writer : undefined;
  };
  const layout = items.map((item, i) => {
    const pkg = packageOf(jobs[i], i);
    return pkg && !item.dependsOn.includes(pkg) ? { ...item, dependsOn: [...item.dependsOn, pkg] } : item;
  });
  const positions = layeredPositions(layout, { column: COLUMN, row: ROW });
  const nodes: JobNode[] = jobs.map((job, i) => ({
    id: ids[i],
    type: "job",
    position: positions.get(ids[i]) ?? { x: 0, y: 0 },
    data: {
      index: i,
      id: typeof job.id === "string" ? job.id : "",
      kind: kindOf(job),
      detail: detailOf(job),
      errors: errors.get(i) ?? 0,
      warnings: warnings.get(i) ?? 0,
      selected: i === selected,
    },
  }));
  const known = new Set(ids);
  const edges: DependencyEdge[] = items.flatMap((item) =>
    item.dependsOn
      .filter((d) => known.has(d))
      .map((d) => ({
        id: `${d}->${item.id}`,
        type: "dependency" as const,
        source: d,
        target: item.id,
        markerEnd: { type: MarkerType.ArrowClosed, width: 16, height: 16 },
        data: { removable: true },
      })),
  );
  // a track job adding to a package the file writes, without waiting for it: the missing order, dashed
  jobs.forEach((job, i) => {
    const writer = packageOf(job, i);
    if (writer && !wouldCycle(items, ids[i], writer)) {
      edges.push({
        id: `${writer}~>${ids[i]}`,
        type: "dependency",
        source: writer,
        target: ids[i],
        selectable: false,
        focusable: false,
        style: { strokeDasharray: "4 4", stroke: "var(--destructive)" },
        data: { removable: false },
      });
    }
  });
  const tallest = Math.max(1, ...[...positions.values()].map((p) => p.y / ROW + 1));
  return { nodes, edges, height: Math.min(380, Math.max(170, tallest * ROW + 70)) };
}

/** The jobs of the file and their order: click a job to edit it, drag between jobs to order them. */
export function PipelineGraph() {
  const jobs = jobsOf(useValue());
  const selected = useBuilder((s) => s.job);
  const openJob = useBuilder((s) => s.openJob);
  const { problems } = useChecked();
  const { nodes, edges, height } = useMemo(() => {
    const errors = new Map<number, number>();
    const warnings = new Map<number, number>();
    for (const p of problems) {
      const i = jobIndexOf(p.path);
      if (i === undefined) continue;
      const into = p.severity === "error" ? errors : warnings;
      into.set(i, (into.get(i) ?? 0) + 1);
    }
    return pipelineOf(jobs, selected, errors, warnings);
  }, [jobs, selected, problems]);
  const items = jobs.map((j, i) => ({ id: typeof j.id === "string" && j.id ? j.id : `#${i + 1}`, dependsOn: dependsOnOf(j) }));
  return (
    <div className="grid gap-1.5">
      <FlowCanvas<JobNode, DependencyEdge>
        aria-label="Pipeline: the jobs of the file and the order they run in"
        className="w-full"
        style={{ height }}
        nodes={nodes}
        edges={edges}
        nodeTypes={nodeTypes}
        edgeTypes={edgeTypes}
        nodesConnectable
        deleteKeyCode={["Backspace", "Delete"]}
        onNodeClick={(_, node) => openJob(node.data.index)}
        isValidConnection={(c) => c.source !== c.target && !wouldCycle(items, c.source, c.target)}
        onConnect={(c) => void addDependency(c.source, c.target)}
        onEdgesDelete={(deleted) => deleted.filter((e) => e.data?.removable).forEach((e) => removeDependency(e.source, e.target))}
        onNodesDelete={() => undefined}
        onBeforeDelete={async ({ edges: toDelete }) => ({ nodes: [], edges: toDelete.filter((e) => e.data?.removable) })}
      />
      <p className="text-xs text-muted-foreground">
        Click a job to edit it. Drag from a job's right dot to another job to make it wait; select an arrow to remove it.
        {edges.some((e) => !e.data?.removable) && (
          <span className="text-destructive"> Dashed: adds to that package without waiting for it. Drag between them, or pick the package in its form.</span>
        )}
      </p>
    </div>
  );
}
