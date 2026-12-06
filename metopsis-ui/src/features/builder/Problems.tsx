import { CircleAlert, CircleCheck, TriangleAlert } from "lucide-react";
import type { ReactNode } from "react";
import { Item, ItemGroup } from "@/components/ui/item";
import { cn } from "@/lib/utils";
import { revealProblem } from "./actions";
import type { Problem } from "./model/problems";

/**
 * A list of problems, each a button that shows where it is (compound components):
 *
 * <pre>
 * &lt;ProblemList problems={problems}>&lt;ProblemList.Empty>No problems&lt;/ProblemList.Empty>&lt;/ProblemList>
 * </pre>
 */
function ProblemListRoot({ problems, children, className }: { problems: readonly Problem[]; children?: ReactNode; className?: string }) {
  if (problems.length === 0) return <>{children}</>;
  return (
    <ItemGroup className={cn("gap-1", className)}>
      {problems.map((p, i) => (
        <ProblemItem key={i} problem={p} />
      ))}
    </ItemGroup>
  );
}

function ProblemItem({ problem }: { problem: Problem }) {
  const Icon = problem.severity === "error" ? CircleAlert : TriangleAlert;
  return (
    <Item asChild size="sm" variant="outline" className="cursor-pointer hover:bg-accent/50">
      <button type="button" onClick={() => revealProblem(problem)} className="w-full text-left">
        <span className="flex shrink-0 items-center self-start pt-0.5">
          <Icon aria-label={problem.severity} className={cn("size-4", problem.severity === "error" ? "text-destructive" : "text-warning")} />
        </span>
        {/* phrasing content only inside a button: spans styled like ItemMedia, ItemContent, ItemTitle, ItemDescription */}
        <span className="flex flex-1 flex-col gap-1">
          <span className="text-sm leading-snug">{problem.message}</span>
          {problem.path.length > 0 && <span className="font-mono text-xs text-muted-foreground">{problem.path.join(".")}</span>}
        </span>
      </button>
    </Item>
  );
}

/** What shows when there is nothing to fix. */
function ProblemListEmpty({ children }: { children: ReactNode }) {
  return (
    <p className="flex items-center gap-2 text-sm text-muted-foreground">
      <CircleCheck className="size-4 text-success" />
      {children}
    </p>
  );
}

export const ProblemList = Object.assign(ProblemListRoot, { Item: ProblemItem, Empty: ProblemListEmpty });
