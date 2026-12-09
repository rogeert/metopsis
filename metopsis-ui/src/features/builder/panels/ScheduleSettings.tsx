import { CalendarClock, Plus, X } from "lucide-react";
import { useId, useMemo, useState } from "react";
import { Button } from "@/components/ui/button";
import { Field, FieldDescription, FieldLabel } from "@/components/ui/field";
import { Input } from "@/components/ui/input";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Badge } from "@/components/ui/badge";
import { JobStatusBadge } from "@/components/JobStatusBadge";
import type { JobView } from "@/api/types";
import { useJobs } from "@/store/jobs";
import { useBound } from "../bound";
import { isObject } from "../model/jobFile";
import { appendIn, deleteIn, setIn } from "../model/yamlDoc";
import { useBuilder } from "../store";

const pad = (n: number) => String(n).padStart(2, "0");

/** `2026-12-08T02:00` for a datetime-local input, in the browser's time zone. */
export function toLocalInput(value: unknown): string {
  if (typeof value !== "string") return "";
  const t = Date.parse(value);
  if (Number.isNaN(t)) return "";
  const d = new Date(t);
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

/** `2026-12-08T02:00:00+01:00`: the browser's local time with its offset, so the server cannot read it in another zone. */
export function fromLocalInput(local: string): string {
  const d = new Date(local);
  const offset = -d.getTimezoneOffset();
  const sign = offset >= 0 ? "+" : "-";
  return `${local.length === 16 ? `${local}:00` : local}${sign}${pad(Math.floor(Math.abs(offset) / 60))}:${pad(Math.abs(offset) % 60)}`;
}

/** The id in its file of a job (`package` for the steps of a package job's master), or null for a step. */
export function fileJobKey(job: JobView): string | null {
  const key = job.labels.job ?? null;
  if (!key) return null;
  if (key.endsWith("/master")) return key.slice(0, -"/master".length);
  return key.includes("/") ? null : key;
}

/**
 * When a job (or, in the defaults, the whole batch) runs: a start time, and jobs of other batches
 * it waits for. Both are kept by the server: the job is queued, but not claimed before its time or
 * before those jobs succeeded (if one fails or is cancelled, this one is skipped).
 */
export function ScheduleSettings({ batch }: { batch?: boolean }) {
  const startId = useId();
  const { path, value: start } = useBound(["startAt"]);
  const { value: after } = useBound(["after"]);
  const entries = Array.isArray(after) ? after : [];
  const setStart = (local: string) =>
    useBuilder.getState().edit((doc) => (local ? setIn(doc, path, fromLocalInput(local)) : deleteIn(doc, path)));
  const removeAfter = (i: number) =>
    useBuilder.getState().edit((doc) => {
      if (entries.length === 1) deleteIn(doc, [...path.slice(0, -1), "after"]);
      else deleteIn(doc, [...path.slice(0, -1), "after", i]);
    });

  return (
    <>
      <Field>
        <FieldLabel htmlFor={startId}>Start at</FieldLabel>
        <div className="flex gap-2">
          <Input id={startId} type="datetime-local" value={toLocalInput(start)} onChange={(e) => setStart(e.target.value)} className="min-w-0" />
          {typeof start === "string" && (
            <Button variant="ghost" size="icon" onClick={() => setStart("")} aria-label="Start when ready">
              <X />
            </Button>
          )}
        </div>
        <FieldDescription className="text-xs">
          {typeof start === "string" && !toLocalInput(start)
            ? `"${start}" is not a date and time the server reads.`
            : batch
              ? "Every job of the batch waits for it. Empty: as soon as possible."
              : "Not started before; empty: as soon as it is ready."}
        </FieldDescription>
      </Field>
      <Field className="col-span-full">
        <FieldLabel>{batch ? "The batch runs after" : "Runs after (other batches)"}</FieldLabel>
        <div className="flex flex-wrap items-center gap-1.5">
          {entries.map((e, i) => (
            <Badge key={i} variant="secondary" className="gap-1 font-mono text-xs">
              {isObject(e) ? `${String(e.group)} / ${String(e.job)}` : String(e)}
              <button type="button" onClick={() => removeAfter(i)} aria-label="Remove" className="rounded-sm opacity-70 hover:opacity-100">
                <X className="size-3" />
              </button>
            </Badge>
          ))}
          <AfterPicker path={[...path.slice(0, -1), "after"]} exists={entries.length > 0} />
        </div>
        <FieldDescription className="text-xs">
          {batch
            ? "A job of a batch already on the server: this batch's jobs start once it succeeded (and are skipped if it fails or is cancelled)."
            : "A job of a batch already on the server: this job starts once it succeeded (and is skipped if it fails or is cancelled)."}
        </FieldDescription>
      </Field>
    </>
  );
}

/** A batch, then one of its jobs, from the jobs this browser knows (the live list). */
function AfterPicker({ path, exists }: { path: (string | number)[]; exists: boolean }) {
  const jobs = useJobs((s) => s.jobs);
  const own = useBuilder((s) => s.text.match(/^group:\s*(.+)$/m)?.[1]?.trim());
  const [open, setOpen] = useState(false);
  const [group, setGroup] = useState<string>("");
  const [job, setJob] = useState<string>("");

  const groups = useMemo(() => {
    const latest = new Map<string, string>();
    for (const j of Object.values(jobs)) {
      if (!j.group || j.group === own) continue;
      const seen = latest.get(j.group);
      if (!seen || j.createdAt > seen) latest.set(j.group, j.createdAt);
    }
    return [...latest.entries()].sort((a, b) => b[1].localeCompare(a[1])).map(([g]) => g);
  }, [jobs, own]);

  const options = useMemo(() => {
    const byKey = new Map<string, JobView>();
    for (const j of Object.values(jobs)) {
      if (j.group !== group) continue;
      const key = fileJobKey(j);
      if (key && (!byKey.has(key) || j.createdAt > byKey.get(key)!.createdAt)) byKey.set(key, j);
    }
    return [...byKey.entries()].sort((a, b) => a[0].localeCompare(b[0]));
  }, [jobs, group]);

  const add = () => {
    useBuilder.getState().edit((doc) => {
      if (exists) appendIn(doc, path, { group, job });
      else setIn(doc, path, [{ group, job }]);
    });
    setOpen(false);
    setJob("");
  };

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <Button variant="outline" size="sm" className="h-7">
          <Plus />
          Add a job
        </Button>
      </PopoverTrigger>
      <PopoverContent align="start" className="grid w-80 gap-3">
        <div className="flex items-center gap-2 text-sm font-medium">
          <CalendarClock className="size-4 text-muted-foreground" />
          Wait for a job of another batch
        </div>
        {groups.length === 0 ? (
          <p className="text-sm text-muted-foreground">No other batch on the server yet: submit one first.</p>
        ) : (
          <>
            <Select
              value={group}
              onValueChange={(g) => {
                setGroup(g);
                setJob("");
              }}
            >
              <SelectTrigger className="w-full" aria-label="Batch">
                <SelectValue placeholder="Batch" />
              </SelectTrigger>
              <SelectContent>
                {groups.map((g) => (
                  <SelectItem key={g} value={g}>
                    {g}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
            <Select value={job} onValueChange={setJob} disabled={!group}>
              <SelectTrigger className="w-full" aria-label="Job">
                <SelectValue placeholder="Job" />
              </SelectTrigger>
              <SelectContent>
                {options.map(([key, j]) => (
                  <SelectItem key={key} value={key}>
                    <span className="font-mono text-xs">{key}</span>
                    <JobStatusBadge status={j.status} className="ml-auto h-4 px-1 text-[10px]" />
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
            <Button size="sm" onClick={add} disabled={!group || !job}>
              Wait for it
            </Button>
          </>
        )}
      </PopoverContent>
    </Popover>
  );
}
