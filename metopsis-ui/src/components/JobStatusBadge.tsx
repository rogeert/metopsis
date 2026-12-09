import { Clock } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { dateTime } from "@/lib/format";
import type { JobState } from "@/api/types";
import { cn } from "@/lib/utils";

const STYLE: Record<JobState, string> = {
  WAITING: "bg-muted text-muted-foreground",
  QUEUED: "bg-secondary text-secondary-foreground border-border",
  RUNNING: "bg-chart-2/15 text-chart-2 border-chart-2/30",
  SUCCEEDED: "bg-success/15 text-success border-success/30",
  FAILED: "bg-destructive/15 text-destructive border-destructive/30",
  CANCELLED: "bg-warning/15 text-warning border-warning/30",
  SKIPPED: "bg-muted text-muted-foreground line-through",
};

/**
 * shadcn Badge coloured by job state (theme tokens only, so dark mode follows). A queued job with a
 * start ahead reads "scheduled"; the time is in its title (and a clock marks a waiting one).
 */
export function JobStatusBadge({ status, scheduled, className }: { status: JobState; scheduled?: string | null; className?: string }) {
  const at = scheduled ? `Starts at ${dateTime(scheduled)}` : undefined;
  return (
    <Badge variant="outline" title={at} className={cn("font-mono text-[11px] tracking-wide", STYLE[status], className)}>
      {status === "RUNNING" && <span className="size-1.5 animate-pulse rounded-full bg-current" aria-hidden />}
      {scheduled && <Clock className="size-3" aria-hidden />}
      {scheduled && status === "QUEUED" ? "scheduled" : status.toLowerCase()}
      {at && <span className="sr-only">, {at}</span>}
    </Badge>
  );
}
