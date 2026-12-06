// Custom component: shadcn has no graph. The one @xyflow/react canvas every graph of the UI uses
// (builder pipeline, jobs board, dry-run plan, job dependencies): xyflow's base CSS only, with
// its colours set from the shadcn tokens in index.css, and zoom controls made of shadcn buttons.
import "@xyflow/react/dist/base.css";
import {
  Background,
  BackgroundVariant,
  type Edge,
  type Node,
  Panel,
  ReactFlow,
  type ReactFlowProps,
  ReactFlowProvider,
  useReactFlow,
} from "@xyflow/react";
import { Maximize, Minus, Plus } from "lucide-react";
import type { CSSProperties, ReactNode } from "react";
import { IconButton } from "@/components/form";
import { ButtonGroup } from "@/components/ui/button-group";
import { cn } from "@/lib/utils";

function ZoomControls() {
  const flow = useReactFlow();
  return (
    <Panel position="bottom-right" className="!m-2">
      <ButtonGroup orientation="vertical" aria-label="Zoom" className="bg-background shadow-xs">
        <IconButton label="Zoom in" variant="outline" size="icon-sm" onClick={() => void flow.zoomIn()}>
          <Plus />
        </IconButton>
        <IconButton label="Zoom out" variant="outline" size="icon-sm" onClick={() => void flow.zoomOut()}>
          <Minus />
        </IconButton>
        <IconButton label="Fit to view" variant="outline" size="icon-sm" onClick={() => void flow.fitView({ padding: 0.2, maxZoom: 1, duration: 200 })}>
          <Maximize />
        </IconButton>
      </ButtonGroup>
    </Panel>
  );
}

/**
 * A read-mostly graph: fitted to its box, not draggable, wheel scrolls the page (zoom with the
 * buttons or Ctrl+wheel), so it never traps the scroll of the page around it.
 */
export function FlowCanvas<N extends Node, E extends Edge>({
  className,
  style,
  children,
  controls = true,
  ...props
}: Omit<ReactFlowProps<N, E>, "style" | "className"> & { className?: string; style?: CSSProperties; children?: ReactNode; controls?: boolean }) {
  // the box gets the size; the flow fills it
  return (
    <div className={cn("metopsis-flow relative rounded-lg border bg-muted/20", className)} style={style}>
      <ReactFlowProvider>
        <ReactFlow<N, E>
          fitView
          fitViewOptions={{ padding: 0.2, maxZoom: 1 }}
          minZoom={0.3}
          maxZoom={1.5}
          nodesDraggable={false}
          nodesConnectable={false}
          preventScrolling={false}
          zoomOnScroll={false}
          panOnScroll={false}
          zoomOnDoubleClick={false}
          attributionPosition="bottom-left"
          {...props}
        >
          <Background variant={BackgroundVariant.Dots} gap={16} size={1} />
          {controls && <ZoomControls />}
          {children}
        </ReactFlow>
      </ReactFlowProvider>
    </div>
  );
}
