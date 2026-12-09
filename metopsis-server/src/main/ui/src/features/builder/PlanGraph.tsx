// Custom component: shadcn has no graph. The dry run's jobs as a graph (@xyflow/react via
// FlowCanvas), styled with the shadcn tokens: every job the server would create, the HLS steps
// with what they encode or write, the pool each runs in, and the order.
import { Handle, MarkerType, type Edge, type Node, type NodeProps, Position } from "@xyflow/react";
import { AudioLines, Captions, Cog, FileText, Film, ListTree, type LucideIcon } from "lucide-react";
import { useMemo } from "react";
import type { PlanView, ValidationView } from "@/api/types";
import { FlowCanvas } from "@/components/graph/FlowCanvas";
import { layeredPositions } from "@/components/graph/layout";
import { cn } from "@/lib/utils";

/** Top to bottom: the review column is narrow, and a plan is a few layers of a few steps. */
const LAYER = 104;
const SIBLING = 244;

const KIND_ICONS: Record<string, LucideIcon> = {
  video: Film,
  audio: AudioLines,
  subtitles: Captions,
  playlist: FileText,
  master: ListTree,
};

interface PlanNodeData extends Record<string, unknown> {
  step: string;
  job: string;
  kind: string | null;
  description: string;
  pool: string;
  merge: boolean;
}

type PlanNode = Node<PlanNodeData, "step">;

function PlanNodeView({ data }: NodeProps<PlanNode>) {
  const Icon = (data.kind && KIND_ICONS[data.kind]) || Cog;
  return (
    <div
      className={cn("grid w-56 gap-1 rounded-lg border bg-card px-3 py-2 text-card-foreground shadow-xs", data.merge && "border-dashed border-ring")}
      title={data.merge ? "Adds the new tracks to the package's master.m3u8" : undefined}
    >
      <Handle type="target" position={Position.Top} isConnectable={false} />
      <span className="flex items-center gap-1.5">
        <Icon className="size-3.5 shrink-0 text-muted-foreground" />
        <span className="truncate font-mono text-xs font-medium">{data.step}</span>
        <span className="ml-auto truncate rounded bg-muted px-1 font-mono text-[10px] text-muted-foreground">{data.job}</span>
      </span>
      <span className="truncate text-[11px] text-muted-foreground" title={data.description}>
        {data.description}
      </span>
      <span className="font-mono text-[10.5px] text-muted-foreground">
        pool <span className="text-foreground">{data.pool}</span>
      </span>
      <Handle type="source" position={Position.Bottom} isConnectable={false} />
    </div>
  );
}

const nodeTypes = { step: PlanNodeView };

/** The node of each job the dry run lists; HLS steps carry their kind and description. Exported for tests. */
export function planGraphOf(validation: ValidationView) {
  const plans = new Map<string, PlanView>(validation.plans.map((p) => [p.key, p]));
  const items = validation.jobs.map((j) => ({ id: j.key, dependsOn: j.dependsOn }));
  const positions = layeredPositions(items, { column: LAYER, row: SIBLING }, true);
  const nodes: PlanNode[] = validation.jobs.map((j) => {
    const slash = j.key.indexOf("/");
    const owner = slash < 0 ? j.key : j.key.slice(0, slash);
    const plan = slash < 0 ? undefined : plans.get(owner);
    const step = plan?.steps.find((s) => s.id === j.key.slice(slash + 1));
    return {
      id: j.key,
      type: "step",
      position: positions.get(j.key) ?? { x: 0, y: 0 },
      data: {
        step: step?.id ?? j.key,
        job: owner,
        kind: step?.kind ?? null,
        description: step?.description ?? j.name,
        pool: j.pool,
        merge: step?.kind === "master" && plan?.master === "merge",
      },
    };
  });
  const edges: Edge[] = validation.jobs.flatMap((j) =>
    j.dependsOn.map((d) => ({ id: `${d}->${j.key}`, source: d, target: j.key, markerEnd: { type: MarkerType.ArrowClosed, width: 14, height: 14 } })),
  );
  const layers = Math.max(1, ...[...positions.values()].map((p) => Math.round(p.y / LAYER) + 1));
  return { nodes, edges, height: Math.min(560, Math.max(150, layers * LAYER + 50)) };
}

export function PlanGraph({ plan }: { plan: ValidationView }) {
  const { nodes, edges, height } = useMemo(() => planGraphOf(plan), [plan]);
  return <FlowCanvas aria-label="The jobs the server would create" className="w-full" style={{ height }} nodes={nodes} edges={edges} nodeTypes={nodeTypes} />;
}
