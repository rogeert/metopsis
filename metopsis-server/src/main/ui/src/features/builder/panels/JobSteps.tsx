import { ArrowLeft, ArrowRight, Check } from "lucide-react";
import { useMemo } from "react";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";
import { jobsOf, taskTypeOf } from "../model/jobFile";
import { jobIndexOf } from "../model/problems";
import { type JobStep, neighbour, type StepInfo, stepOfProblem } from "../model/steps";
import { summarize } from "../model/summary";
import { useBuilder } from "../store";
import { useChecked, useValue } from "../useJobFile";

/** Errors of job `index`, per step: the stepper and the overview mark where to look. */
export function useStepErrors(index: number): Map<JobStep, number> {
  const { problems } = useChecked();
  const type = taskTypeOf(jobsOf(useValue())[index] ?? {});
  return useMemo(() => {
    const counts = new Map<JobStep, number>();
    for (const p of problems) {
      if (p.severity !== "error" || jobIndexOf(p.path) !== index) continue;
      const step = stepOfProblem(p.path, type);
      counts.set(step, (counts.get(step) ?? 0) + 1);
    }
    return counts;
  }, [problems, index, type]);
}

/**
 * The job's steps as a row of cards: each says what is picked in it so far, in a line or two, and
 * opens it; the current one is marked, done ones get a check, ones with errors their count. The
 * overview and the stepper in one (custom: shadcn has no stepper; built from its tokens).
 */
export function StepCards({ steps, index, current }: { steps: readonly StepInfo[]; index: number; current: JobStep }) {
  const job = jobsOf(useValue())[index] ?? {};
  const setStep = useBuilder((s) => s.setStep);
  const errors = useStepErrors(index);
  const items = summarize(job);
  const at = Math.max(0, steps.findIndex((s) => s.id === current));
  return (
    // as many columns as steps, so they always fit side by side; a narrow page scrolls them
    <nav aria-label="Steps" className="-mx-1 overflow-x-auto px-1 pb-1">
      <ol className={cn("grid min-w-max auto-cols-[9.5rem] grid-flow-col gap-2 @xl:min-w-0 @xl:auto-cols-auto @xl:grid-flow-row", COLUMNS[steps.length])}>
        {steps.map((s, i) => {
          const count = errors.get(s.id) ?? 0;
          const active = i === at;
          const passed = i < at && count === 0;
          const mine = items.filter((item) => item.step === s.id);
          return (
            <li key={s.id} className="min-w-0">
              <button
                type="button"
                onClick={() => setStep(s.id)}
                aria-current={active ? "step" : undefined}
                title={[s.description, ...mine.map((m) => `${m.label}: ${m.value}`)].join("\n")}
                className={cn(
                  "grid h-full w-full min-w-0 content-start gap-1.5 rounded-lg border bg-card p-2.5 text-left transition-colors hover:bg-accent/50",
                  active && "border-primary ring-1 ring-primary",
                  count > 0 && "border-destructive",
                )}
              >
                <span className="flex min-w-0 items-center gap-2">
                  <span
                    className={cn(
                      "flex size-5 shrink-0 items-center justify-center rounded-full border text-[11px] tabular-nums text-muted-foreground",
                      active && "border-primary bg-primary text-primary-foreground",
                      passed && "border-primary text-primary",
                      count > 0 && "border-destructive bg-destructive text-white",
                    )}
                  >
                    {count > 0 ? count : passed ? <Check className="size-3" /> : i + 1}
                  </span>
                  <span className={cn("truncate text-sm", active ? "font-medium" : "text-muted-foreground")}>{s.label}</span>
                  {count > 0 && <span className="sr-only">({count} errors)</span>}
                </span>
                {mine.slice(0, 2).map((m, j) => (
                  <span
                    key={j}
                    className={cn(
                      "text-xs break-words",
                      // the first line may wrap once (it says the most), the second stays one line
                      j === 0 ? "line-clamp-2" : "truncate",
                      m.label === "Id" && "font-mono",
                      m.unset ? "text-muted-foreground italic" : "text-foreground/80",
                    )}
                  >
                    {m.value}
                  </span>
                ))}
              </button>
            </li>
          );
        })}
      </ol>
    </nav>
  );
}

const COLUMNS: Record<number, string> = { 3: "@xl:grid-cols-3", 5: "@xl:grid-cols-5" };

/** The store's step when this job has it, else its first (a task type change removes steps). */
export function useCurrentStep(steps: readonly StepInfo[]): JobStep {
  const step = useBuilder((s) => s.step);
  return steps.some((s) => s.id === step) ? step : steps[0].id;
}

/** Back and Next, with where they go; the last step points to Review & submit. */
export function StepFooter({ steps, current }: { steps: readonly StepInfo[]; current: JobStep }) {
  const setStep = useBuilder((s) => s.setStep);
  const setSection = useBuilder((s) => s.setSection);
  const back = neighbour(steps, current, -1);
  const next = neighbour(steps, current, 1);
  const label = (id: JobStep | null) => steps.find((s) => s.id === id)?.label;
  return (
    <div className="flex items-center justify-between gap-2 border-t pt-4">
      {back ? (
        <Button variant="ghost" size="sm" onClick={() => setStep(back)}>
          <ArrowLeft />
          {label(back)}
        </Button>
      ) : (
        <span />
      )}
      {next ? (
        <Button size="sm" onClick={() => setStep(next)}>
          Next: {label(next)}
          <ArrowRight />
        </Button>
      ) : (
        <Button size="sm" onClick={() => setSection("review")}>
          Review & submit
          <ArrowRight />
        </Button>
      )}
    </div>
  );
}
