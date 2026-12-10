import { ArrowDown, ArrowUp, Copy, Film, FolderSearch, Plus, Trash2 } from "lucide-react";
import { Fragment } from "react";
import { useNavigate, useSearchParams } from "react-router";
import { FormSection, IconButton, OptionCards } from "@/components/form";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { ButtonGroup } from "@/components/ui/button-group";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Empty, EmptyContent, EmptyDescription, EmptyHeader, EmptyMedia, EmptyTitle } from "@/components/ui/empty";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { addJob, duplicateJob, moveJob, removeJob, setTaskType } from "../actions";
import { Bound } from "../bound";
import { KIND_ICONS } from "../kinds";
import { JOB_KINDS, jobsOf, kindOf, TASK_TYPES, type TaskType, taskTypeOf } from "../model/jobFile";
import { PipelineGraph } from "../PipelineGraph";
import { useBuilder } from "../store";
import { useErrorCounts, useValue } from "../useJobFile";
import { HlsTaskForm } from "./HlsTaskForm";
import { ExtractTaskForm, FfmpegTaskForm, ThumbnailsTaskForm } from "./OtherTaskForms";
import { RunSettings } from "./RunSettings";
import { ScheduleSettings } from "./ScheduleSettings";
import { SourcePanel } from "./SourcePanel";
import { TrackTaskForm } from "./TrackTaskForm";
import { StepCards, StepFooter, useCurrentStep } from "./JobSteps";
import { stepsFor } from "../model/steps";

const GROUPS = [...new Set(JOB_KINDS.map((k) => k.group))];

/** The task types as cards, each with its icon. */
const TASK_CARDS = TASK_TYPES.map((t) => {
  const Icon = KIND_ICONS[t.value];
  return {
    ...t,
    label: (
      <span className="inline-flex items-center gap-1.5">
        <Icon className="size-4 text-muted-foreground" />
        {t.label}
      </span>
    ),
  };
});

export function AddJobMenu({ variant = "outline" }: { variant?: "outline" | "default" }) {
  const navigate = useNavigate();
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant={variant} size="sm">
          <Plus />
          Add job
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-84">
        <DropdownMenuItem onSelect={() => navigate("/sources")} className="items-start gap-3 py-2">
          <FolderSearch className="mt-0.5" />
          <span className="grid gap-0.5">
            <span className="font-medium">From a source file…</span>
            <span className="text-xs text-muted-foreground">Pick a file on the server, then the tracks to package or extract</span>
          </span>
        </DropdownMenuItem>
        <DropdownMenuSeparator />
        {GROUPS.map((group, g) => (
          <Fragment key={group}>
            {g > 0 && <DropdownMenuSeparator />}
            <DropdownMenuLabel className="text-xs text-muted-foreground">{group}</DropdownMenuLabel>
            {JOB_KINDS.filter((k) => k.group === group).map((k) => {
              const Icon = KIND_ICONS[k.value];
              return (
                <DropdownMenuItem key={k.value} onSelect={() => addJob(k.value)} className="items-start gap-3 py-2">
                  <Icon className="mt-0.5" />
                  <span className="grid gap-0.5">
                    <span className="font-medium">{k.label}</span>
                    <span className="text-xs text-muted-foreground">{k.description}</span>
                  </span>
                </DropdownMenuItem>
              );
            })}
          </Fragment>
        ))}
      </DropdownMenuContent>
    </DropdownMenu>
  );
}

/** The jobs of the file, one at a time: what it runs, when, and how. */
export function JobsPanel() {
  const jobs = jobsOf(useValue());
  const selected = useBuilder((s) => s.job);
  // a file picked on the Sources page: its tracks, to make jobs of
  const [params, setParams] = useSearchParams();
  const source = params.get("source");
  const panel = source && (
    <SourcePanel
      file={source}
      onClose={() =>
        setParams((p) => {
          const n = new URLSearchParams(p);
          n.delete("source");
          return n;
        })
      }
    />
  );
  if (jobs.length === 0) {
    return panel || (
      <Empty className="border border-dashed">
        <EmptyHeader>
          <EmptyMedia variant="icon">
            <Film />
          </EmptyMedia>
          <EmptyTitle>No jobs yet</EmptyTitle>
          <EmptyDescription>
            A job packages a video or audio as HLS, adds a dub or subtitles to a package, makes thumbnails, or runs an FFmpeg command.
          </EmptyDescription>
        </EmptyHeader>
        <EmptyContent>
          <AddJobMenu variant="default" />
        </EmptyContent>
      </Empty>
    );
  }
  // one thing at a time: the source's tracks, or the jobs they become (closing it shows the jobs)
  if (panel) return panel;
  const index = Math.min(selected, jobs.length - 1);
  return (
    <>
      {/* one job has no pipeline to look at: the graph appears with the second */}
      {jobs.length > 1 && <PipelineGraph />}
      <JobEditor key={index} index={index} />
    </>
  );
}

function JobSwitcher({ index }: { index: number }) {
  const jobs = jobsOf(useValue());
  const errors = useErrorCounts();
  const openJob = useBuilder((s) => s.openJob);
  return (
    <Select value={String(index)} onValueChange={(v) => openJob(Number(v))}>
      <SelectTrigger size="sm" className="min-w-40 font-mono text-xs" aria-label="Job">
        <SelectValue />
      </SelectTrigger>
      <SelectContent>
        {jobs.map((j, i) => (
          <SelectItem key={i} value={String(i)} className="font-mono text-xs">
            {typeof j.id === "string" && j.id ? j.id : `job ${i + 1}`}
            {(errors.jobs.get(i) ?? 0) > 0 && (
              <span className="text-destructive">
                <span aria-hidden>●</span>
                <span className="sr-only">has errors</span>
              </span>
            )}
          </SelectItem>
        ))}
      </SelectContent>
    </Select>
  );
}

function JobEditor({ index }: { index: number }) {
  const jobs = jobsOf(useValue());
  const job = jobs[index];
  const type = taskTypeOf(job);
  const kind = kindOf(job);
  const ids = jobs.map((j) => (typeof j.id === "string" ? j.id : "")).filter((id, i) => id && i !== index);
  const steps = stepsFor(type);
  const step = useCurrentStep(steps);
  return (
    <Bound.Scope path={["jobs", index]}>
      <div className="flex flex-wrap items-center gap-2 rounded-lg border bg-muted/30 p-2">
        <JobSwitcher index={index} />
        {kind && <Badge variant="secondary">{JOB_KINDS.find((k) => k.value === kind)?.label}</Badge>}
        <span className="text-xs text-muted-foreground">
          {index + 1} of {jobs.length}
        </span>
        <div className="ml-auto flex items-center gap-1">
          <ButtonGroup>
            <IconButton label="Move up" variant="outline" disabled={index === 0} onClick={() => moveJob(index, -1)}>
              <ArrowUp />
            </IconButton>
            <IconButton label="Move down" variant="outline" disabled={index === jobs.length - 1} onClick={() => moveJob(index, 1)}>
              <ArrowDown />
            </IconButton>
          </ButtonGroup>
          <IconButton label="Duplicate" onClick={() => duplicateJob(index)}>
            <Copy />
          </IconButton>
          <IconButton label="Remove" onClick={() => removeJob(index)} className="hover:text-destructive">
            <Trash2 />
          </IconButton>
          <AddJobMenu />
        </div>
      </div>

      <StepCards steps={steps} index={index} current={step} />

      {step === "task" && (
        <FormSection>
          <FormSection.Header title="Task" description="What the job does. Its id names it in the batch (and in Runs after); the name is what people read." />
          <FormSection.Content>
            <Bound.Scope path={["task"]}>
              <div className="col-span-full">
                <OptionCards
                  label="Task type"
                  columns={3}
                  value={type ?? null}
                  options={TASK_CARDS}
                  onChange={(v) => v !== type && setTaskType(index, v as TaskType)}
                />
              </div>
            </Bound.Scope>
            <Bound.Text name="id" label="Id" mono placeholder="movie" doc="Letters, digits, - _ . ; unique in the file." />
            <Bound.Text name="name" label="Name" placeholder="Manchester by the Sea (HLS)" />
          </FormSection.Content>
        </FormSection>
      )}

      {step !== "task" && step !== "run" && (
        <Bound.Scope path={["task"]}>
          {type === "hls" && (step === "source" || step === "encoding" || step === "packaging") && <HlsTaskForm pool={job.pool} step={step} />}
          {step === "settings" && (type === "hls-audio" || type === "hls-subtitles") && <TrackTaskForm type={type} index={index} />}
          {step === "settings" && type === "extract" && <ExtractTaskForm />}
          {step === "settings" && type === "thumbnails" && <ThumbnailsTaskForm />}
          {step === "settings" && type === "ffmpeg" && <FfmpegTaskForm />}
          {step === "settings" && !type && <p className="text-sm text-muted-foreground">Choose a task type in the Task step first.</p>}
        </Bound.Scope>
      )}

      {step === "run" && (
        <>
          <FormSection>
            <FormSection.Header title="Order" description="Jobs of this batch that must succeed first. If one fails, this one is cancelled." />
            <FormSection.Content>
              <Bound.Tags name="dependsOn" label="Runs after" placeholder="No dependency: starts at once" suggestions={ids} className="col-span-full" />
            </FormSection.Content>
          </FormSection>
          <FormSection>
            <FormSection.Header title="Running" description="Unset fields take the file's defaults." />
            <FormSection.Content>
              <RunSettings inherited />
            </FormSection.Content>
          </FormSection>
          <FormSection>
            <FormSection.Header title="When it runs" description="A start time, and jobs of other batches to wait for. Unset: the batch's, then as soon as it is ready." />
            <FormSection.Content>
              <ScheduleSettings />
            </FormSection.Content>
          </FormSection>
        </>
      )}

      <StepFooter steps={steps} current={step} />
    </Bound.Scope>
  );
}
