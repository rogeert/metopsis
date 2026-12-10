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
 * What the job does, in a few lines: everything picked so far, each line a button to the step
 * that changes it (custom: shadcn has no summary list; built from its tokens).
 */
export function JobOverview({ index, current }: { index: number; current: JobStep }) {
  const job = jobsOf(useValue())[index] ?? {};
  const setStep = useBuilder((s) => s.setStep);
  const errors = useStepErrors(index);
  const items = summarize(job);
  return (
    <section aria-label="Overview" className="rounded-lg border bg-card">
      <ul className="grid divide-y @2xl:grid-cols-2 @2xl:divide-y-0 @2xl:[&>*:nth-child(n+3)]:border-t @2xl:[&>*:nth-child(even)]:border-l">
        {items.map((item, i) => {
          const failing = (errors.get(item.step) ?? 0) > 0;
          return (
            <li key={i} className="min-w-0">
              <button
                type="button"
                onClick={() => setStep(item.step)}
                className={cn(
                  "flex w-full min-w-0 items-baseline gap-3 px-3 py-2 text-left text-sm transition-colors hover:bg-accent/50",
                  item.step === current && "bg-accent/40",
                )}
              >
                <span className="w-16 shrink-0 text-xs text-muted-foreground">{item.label}</span>
                <span className={cn("min-w-0 flex-1 truncate", item.unset && "text-muted-foreground italic", failing && "text-destructive")} title={item.value}>
                  {item.value}
                </span>
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

/**
 * The steps of the job, numbered; done ones (visited and without errors) show a check, ones with
 * errors their count (custom: shadcn has no stepper; built from its tokens).
 */
export function StepNav({ steps, index, current }: { steps: readonly StepInfo[]; index: number; current: JobStep }) {
  const setStep = useBuilder((s) => s.setStep);
  const errors = useStepErrors(index);
  const at = Math.max(0, steps.findIndex((s) => s.id === current));
  return (
    <nav aria-label="Steps" className="-mx-1 overflow-x-auto px-1">
      <ol className="flex min-w-max items-center gap-1">
        {steps.map((s, i) => {
          const count = errors.get(s.id) ?? 0;
          const active = i === at;
          const passed = i < at && count === 0;
          return (
            <li key={s.id} className="flex items-center gap-1">
              {i > 0 && <span aria-hidden className={cn("h-px w-3 @xl:w-8", i <= at ? "bg-primary" : "bg-border")} />}
              <button
                type="button"
                onClick={() => setStep(s.id)}
                aria-current={active ? "step" : undefined}
                title={s.description}
                className={cn(
                  "flex items-center gap-2 rounded-full p-1 text-sm transition-colors hover:bg-accent @xl:pr-3",
                  active ? "pr-3 font-medium text-foreground" : "text-muted-foreground",
                )}
              >
                <span
                  className={cn(
                    "flex size-6 shrink-0 items-center justify-center rounded-full border text-xs tabular-nums",
                    active && "border-primary bg-primary text-primary-foreground",
                    passed && "border-primary text-primary",
                    count > 0 && "border-destructive bg-destructive text-white",
                  )}
                >
                  {count > 0 ? count : passed ? <Check className="size-3.5" /> : i + 1}
                </span>
                {/* narrow: only the current step keeps its label, the others their number */}
                <span className={cn(!active && "@max-xl:sr-only")}>{s.label}</span>
                {count > 0 && <span className="sr-only">({count} errors)</span>}
              </button>
            </li>
          );
        })}
      </ol>
    </nav>
  );
}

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
