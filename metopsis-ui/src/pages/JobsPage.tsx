import { useMemo, useRef, useState } from "react";
import { Link, useSearchParams } from "react-router";
import {
  createColumnHelper,
  rowSelectionFeature,
  type RowSelectionState,
  tableFeatures,
  useTable,
} from "@tanstack/react-table";
import { useVirtualizer } from "@tanstack/react-virtual";
import { ChevronDown, FilePlus2, Network, Search, Table2, XCircle } from "lucide-react";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
  AlertDialogTrigger,
} from "@/components/ui/alert-dialog";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import {
  DropdownMenu,
  DropdownMenuCheckboxItem,
  DropdownMenuContent,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Input } from "@/components/ui/input";
import { Progress } from "@/components/ui/progress";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { ToggleGroup, ToggleGroupItem } from "@/components/ui/toggle-group";
import { Page } from "@/components/page";
import { JobStatusBadge } from "@/components/JobStatusBadge";
import { isTerminal, JOB_STATES, type JobState, type JobView, scheduledFor } from "@/api/types";
import { runTime, timeAgo } from "@/lib/format";
import { useNow } from "@/lib/useNow";
import { api, describeError } from "@/api/client";
import { loadOlderJobs } from "@/live/olderJobs";
import { jobsStore, useJobs } from "@/store/jobs";
import { cancelGroup, cancelJobs } from "./jobActions";
import { JobsBoard } from "./JobsBoard";

const ALL_GROUPS = "__all__";
const ROW_HEIGHT = 41;

const features = tableFeatures({ rowSelectionFeature });
const column = createColumnHelper<typeof features, JobView>();

function ProgressCell({ job }: { job: JobView }) {
  if (job.status !== "RUNNING") return null;
  const percent = job.progress?.percent;
  return (
    <div className="flex items-center gap-2" title={job.progress?.detail ?? undefined}>
      {percent == null ? (
        <span className="text-xs text-muted-foreground">{job.progress?.detail ?? "running"}</span>
      ) : (
        <>
          <Progress value={percent} className="h-1.5 w-24" />
          <span className="w-10 text-right font-mono text-xs tabular-nums">{percent.toFixed(0)}%</span>
        </>
      )}
    </div>
  );
}

function RunTime({ job }: { job: JobView }) {
  // only running rows re-render every second
  const now = useNow(job.finishedAt ? 3_600_000 : 1000);
  return <span className="font-mono text-xs tabular-nums">{runTime(job.startedAt, job.finishedAt, now)}</span>;
}

const columns = column.columns([
  column.display({
    id: "select",
    header: ({ table }) => (
      <Checkbox
        aria-label="Select all"
        checked={table.getIsAllRowsSelected() ? true : table.getIsSomeRowsSelected() ? "indeterminate" : false}
        onCheckedChange={(value) => table.toggleAllRowsSelected(value === true)}
      />
    ),
    cell: ({ row }) => (
      <Checkbox
        aria-label="Select job"
        checked={row.getIsSelected()}
        onCheckedChange={(value) => row.toggleSelected(value === true)}
      />
    ),
  }),
  column.accessor("name", {
    header: "Job",
    cell: ({ row }) => (
      <Link to={`/jobs/${row.original.id}`} className="font-medium hover:underline">
        {row.original.name}
      </Link>
    ),
  }),
  column.accessor("group", {
    header: "Group",
    cell: ({ getValue }) => <span className="text-muted-foreground">{getValue() ?? "—"}</span>,
  }),
  column.accessor("status", { header: "Status", cell: ({ getValue, row }) => <JobStatusBadge status={getValue()} scheduled={scheduledFor(row.original)} /> }),
  column.display({ id: "progress", header: "Progress", cell: ({ row }) => <ProgressCell job={row.original} /> }),
  column.accessor("pool", { header: "Pool", cell: ({ getValue }) => <span className="font-mono text-xs">{getValue()}</span> }),
  column.display({
    id: "attempt",
    header: "Try",
    cell: ({ row }) => (
      <span className="font-mono text-xs tabular-nums">
        {row.original.attempt}/{row.original.maxAttempts}
      </span>
    ),
  }),
  column.accessor("createdAt", {
    header: "Created",
    cell: ({ getValue }) => <span title={getValue()}>{timeAgo(getValue())}</span>,
  }),
  column.display({ id: "time", header: "Time", cell: ({ row }) => <RunTime job={row.original} /> }),
]);

function useFilters() {
  const [params, setParams] = useSearchParams();
  const statuses = params.getAll("status") as JobState[];
  const group = params.get("group");
  const text = params.get("q") ?? "";
  const view: "table" | "board" = params.get("view") === "board" ? "board" : "table";
  function update(change: (p: URLSearchParams) => void) {
    setParams((p) => {
      const next = new URLSearchParams(p);
      change(next);
      return next;
    }, { replace: true });
  }
  return {
    statuses,
    group,
    text,
    view,
    setView(value: "table" | "board") {
      update((p) => (value === "board" ? p.set("view", "board") : p.delete("view")));
    },
    toggleStatus(status: JobState, on: boolean) {
      update((p) => {
        const rest = p.getAll("status").filter((s) => s !== status);
        p.delete("status");
        for (const s of on ? [...rest, status] : rest) p.append("status", s);
      });
    },
    setGroup(value: string | null) {
      update((p) => (value ? p.set("group", value) : p.delete("group")));
    },
    setText(value: string) {
      update((p) => (value ? p.set("q", value) : p.delete("q")));
    },
  };
}

export function JobsPage() {
  const jobs = useJobs((s) => s.jobs);
  const loaded = useJobs((s) => s.loaded);
  const loadError = useJobs((s) => s.loadError);
  const filters = useFilters();
  const [rowSelection, setRowSelection] = useState<RowSelectionState>({});
  const [olderDone, setOlderDone] = useState(false);
  const [olderBusy, setOlderBusy] = useState(false);
  const [olderError, setOlderError] = useState<string | null>(null);

  async function loadOlder() {
    setOlderBusy(true);
    setOlderError(null);
    try {
      const { done } = await loadOlderJobs(jobsStore, async (before, limit) => {
        const { data, error, response } = await api.GET("/api/jobs", { params: { query: { before, limit } } });
        if (!data) throw new Error(describeError(error, response));
        return data;
      });
      setOlderDone(done);
    } catch (e) {
      // an unknown or purged cursor is a 400: offer to reload from the newest
      setOlderError(e instanceof Error ? e.message : String(e));
    } finally {
      setOlderBusy(false);
    }
  }

  const all = useMemo(() => Object.values(jobs), [jobs]);
  const groups = useMemo(() => [...new Set(all.map((j) => j.group).filter((g): g is string => !!g))].sort(), [all]);
  const data = useMemo(() => {
    const statuses = new Set(filters.statuses);
    const text = filters.text.toLowerCase();
    return all
      .filter((j) => statuses.size === 0 || statuses.has(j.status))
      .filter((j) => !filters.group || j.group === filters.group)
      .filter((j) => !text || j.name.toLowerCase().includes(text) || j.id.startsWith(text))
      .sort((a, b) => b.createdAt.localeCompare(a.createdAt) || a.name.localeCompare(b.name));
  }, [all, filters.statuses, filters.group, filters.text]);

  const table = useTable({
    features,
    columns,
    data,
    getRowId: (job) => job.id,
    state: { rowSelection },
    onRowSelectionChange: setRowSelection,
  });
  const rows = table.getRowModel().rows;
  const scrollRef = useRef<HTMLDivElement>(null);
  const virtualizer = useVirtualizer({
    count: rows.length,
    getScrollElement: () => scrollRef.current,
    estimateSize: () => ROW_HEIGHT,
    getItemKey: (index) => rows[index].id,
    overscan: 10,
  });
  const items = virtualizer.getVirtualItems();
  const paddingTop = items.length > 0 ? items[0].start : 0;
  const paddingBottom = items.length > 0 ? virtualizer.getTotalSize() - items[items.length - 1].end : 0;

  // only rows the filters show: a selection made before a filter change must not cancel hidden jobs
  const visible = useMemo(() => new Set(data.map((j) => j.id)), [data]);
  const cancellable = Object.keys(rowSelection).filter(
    (id) => rowSelection[id] && visible.has(id) && jobs[id] && !isTerminal(jobs[id].status),
  );

  return (
    <Page>
      <Page.Header crumbs={[{ label: "Jobs" }, ...(filters.group ? [{ label: filters.group }] : [])]}>
        <Page.Actions>
          <ToggleGroup
            type="single"
            variant="outline"
            size="sm"
            value={filters.view}
            onValueChange={(v) => v && filters.setView(v as "table" | "board")}
            aria-label="How to show the jobs"
          >
            <ToggleGroupItem value="table" title="Every job, in a table" aria-label="Table">
              <Table2 />
              <span className="max-md:sr-only">Table</span>
            </ToggleGroupItem>
            <ToggleGroupItem value="board" title="Live batches, as graphs" aria-label="Board">
              <Network />
              <span className="max-md:sr-only">Board</span>
            </ToggleGroupItem>
          </ToggleGroup>
          <Button size="sm" asChild>
            <Link to="/submit">
              <FilePlus2 />
              New job file
            </Link>
          </Button>
        </Page.Actions>
      </Page.Header>
      {filters.view === "board" ? (
        <Page.Body scroll={false} className="flex min-h-0 flex-col p-4 md:p-6">
          {loadError && (
            <Alert variant="destructive" className="mb-4">
              <AlertTitle>Could not load the jobs</AlertTitle>
              <AlertDescription>{loadError}</AlertDescription>
            </Alert>
          )}
          {loaded ? <JobsBoard jobs={filters.group ? all.filter((j) => j.group === filters.group) : all} /> : <Skeleton className="h-64 w-full" />}
        </Page.Body>
      ) : (
      <Page.Body scroll={false} className="flex flex-col gap-3 p-4 md:p-6">
      <div className="flex flex-wrap items-center gap-2">
        <div className="relative">
          <Search className="absolute top-2.5 left-2.5 size-4 text-muted-foreground" />
          <Input
            placeholder="Filter by name or id"
            value={filters.text}
            onChange={(e) => filters.setText(e.target.value)}
            className="w-64 pl-8"
          />
        </div>
        <DropdownMenu>
          <DropdownMenuTrigger asChild>
            <Button variant="outline">
              Status{filters.statuses.length > 0 && ` (${filters.statuses.length})`}
              <ChevronDown />
            </Button>
          </DropdownMenuTrigger>
          <DropdownMenuContent>
            {JOB_STATES.map((status) => (
              <DropdownMenuCheckboxItem
                key={status}
                checked={filters.statuses.includes(status)}
                onCheckedChange={(on) => filters.toggleStatus(status, on === true)}
                onSelect={(e) => e.preventDefault()}
              >
                <JobStatusBadge status={status} />
              </DropdownMenuCheckboxItem>
            ))}
          </DropdownMenuContent>
        </DropdownMenu>
        <Select value={filters.group ?? ALL_GROUPS} onValueChange={(v) => filters.setGroup(v === ALL_GROUPS ? null : v)}>
          <SelectTrigger className="w-48">
            <SelectValue placeholder="Group" />
          </SelectTrigger>
          <SelectContent>
            <SelectItem value={ALL_GROUPS}>All groups</SelectItem>
            {groups.map((g) => (
              <SelectItem key={g} value={g}>
                {g}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
        <span className="text-sm text-muted-foreground">
          {data.length} of {all.length}
        </span>
        <div className="ml-auto flex gap-2">
          {cancellable.length > 0 && (
            <Button
              variant="outline"
              onClick={() => {
                void cancelJobs(cancellable);
                setRowSelection({});
              }}
            >
              <XCircle />
              Cancel {cancellable.length}
            </Button>
          )}
          {filters.group && (
            <AlertDialog>
              <AlertDialogTrigger asChild>
                <Button variant="destructive">Cancel group</Button>
              </AlertDialogTrigger>
              <AlertDialogContent>
                <AlertDialogHeader>
                  <AlertDialogTitle>Cancel every job of {filters.group}?</AlertDialogTitle>
                  <AlertDialogDescription>
                    Running jobs are stopped and waiting ones will not start. Finished jobs keep their results.
                  </AlertDialogDescription>
                </AlertDialogHeader>
                <AlertDialogFooter>
                  <AlertDialogCancel>Keep running</AlertDialogCancel>
                  <AlertDialogAction onClick={() => void cancelGroup(filters.group!)}>Cancel group</AlertDialogAction>
                </AlertDialogFooter>
              </AlertDialogContent>
            </AlertDialog>
          )}
        </div>
      </div>

      {loadError && (
        <Alert variant="destructive">
          <AlertTitle>Could not load the jobs</AlertTitle>
          <AlertDescription>{loadError}</AlertDescription>
        </Alert>
      )}

      {/* shadcn Table, with the body virtualized (spacer rows) so thousands of jobs stay smooth */}
      <div ref={scrollRef} className="min-h-0 flex-1 overflow-auto rounded-md border">
        <Table>
          <TableHeader className="sticky top-0 z-10 bg-background">
            {table.getHeaderGroups().map((group) => (
              <TableRow key={group.id}>
                {group.headers.map((header) => (
                  <TableHead key={header.id} className={header.id === "select" ? "w-10" : undefined}>
                    {header.isPlaceholder ? null : <table.FlexRender header={header} />}
                  </TableHead>
                ))}
              </TableRow>
            ))}
          </TableHeader>
          <TableBody>
            {!loaded &&
              Array.from({ length: 8 }, (_, i) => (
                <TableRow key={i}>
                  <TableCell colSpan={columns.length}>
                    <Skeleton className="h-5 w-full" />
                  </TableCell>
                </TableRow>
              ))}
            {loaded && rows.length === 0 && (
              <TableRow>
                <TableCell colSpan={columns.length} className="h-24 text-center text-muted-foreground">
                  {all.length === 0 ? (
                    <>
                      No jobs yet. <Link to="/submit" className="underline">Build a job file</Link>.
                    </>
                  ) : (
                    "No job matches the filters."
                  )}
                </TableCell>
              </TableRow>
            )}
            {paddingTop > 0 && <tr style={{ height: paddingTop }} aria-hidden />}
            {items.map((item) => {
              const row = rows[item.index];
              return (
                <TableRow key={row.id} data-state={row.getIsSelected() ? "selected" : undefined} style={{ height: ROW_HEIGHT }}>
                  {row.getAllCells().map((cell) => (
                    <TableCell key={cell.id}>
                      <table.FlexRender cell={cell} />
                    </TableCell>
                  ))}
                </TableRow>
              );
            })}
            {paddingBottom > 0 && <tr style={{ height: paddingBottom }} aria-hidden />}
          </TableBody>
        </Table>
      </div>
      {loaded && !olderDone && all.length > 0 && (
        <div className="flex flex-wrap items-center justify-center gap-2">
          {olderError && <span className="text-sm text-destructive">{olderError}</span>}
          {olderError && (
            <Button variant="outline" size="sm" onClick={() => window.location.reload()}>
              Reload from newest
            </Button>
          )}
          <Button variant="outline" size="sm" disabled={olderBusy} onClick={() => void loadOlder()}>
            Load older jobs
          </Button>
        </div>
      )}
      </Page.Body>
      )}
    </Page>
  );
}
