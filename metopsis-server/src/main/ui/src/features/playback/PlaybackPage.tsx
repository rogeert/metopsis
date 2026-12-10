import { Check, ChevronsUpDown, Copy, Link2, Lock, Play, ShieldCheck } from "lucide-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import { useSearchParams } from "react-router";
import { toast } from "sonner";
import { api, unwrap } from "@/api/client";
import type { PlaybackCheckView, PlaybackLinkView, PlaybackPackageView, PlaybackView } from "@/api/types";
import { Page } from "@/components/page";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Command, CommandEmpty, CommandGroup, CommandInput, CommandItem, CommandList } from "@/components/ui/command";
import { Field, FieldDescription, FieldLabel } from "@/components/ui/field";
import { Input } from "@/components/ui/input";
import { InputGroup, InputGroupAddon, InputGroupButton, InputGroupInput } from "@/components/ui/input-group";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { Spinner } from "@/components/ui/spinner";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { dateTime } from "@/lib/format";
import { cn } from "@/lib/utils";
import { lifetimes, type LogEntry, packageOfMaster } from "./model";
import { Player } from "./Player";

/**
 * Plays a package through nginx with a signed link, as a viewer would, and checks that nginx
 * refuses everything else. `?package=<path>` or `?master=<absolute path>` preselects one.
 */
export function PlaybackPage() {
  const [params] = useSearchParams();
  const [view, setView] = useState<PlaybackView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [selected, setSelected] = useState<string | null>(null);

  useEffect(() => {
    api
      .GET("/api/playback")
      .then((r) => {
        const v = unwrap(r);
        setView(v);
        const master = params.get("master");
        const wanted = params.get("package") ?? (master ? packageOfMaster(v.mediaRoot, master, v.packages)?.path : undefined);
        setSelected(v.packages.find((p) => p.path === wanted)?.path ?? v.packages[0]?.path ?? null);
      })
      .catch((e: unknown) => setError(e instanceof Error ? e.message : String(e)));
  }, [params]);

  const pkg = view?.packages.find((p) => p.path === selected) ?? null;
  return (
    <Page>
      <Page.Header crumbs={[{ label: "Playback" }]} />
      <Page.Body width="max-w-6xl">
        <Page.Intro
          title="Playback"
          description="Plays a package through nginx with a signed link, the way a viewer would, and checks that nginx refuses everything else."
        />
        {error && (
          <Alert variant="destructive">
            <AlertTitle>Could not read the playback settings</AlertTitle>
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        )}
        {view === null && !error && <Skeleton className="h-64 w-full" />}
        {view && !view.configured && (
          <Alert>
            <AlertTitle>Playback is not configured</AlertTitle>
            <AlertDescription>
              {view.problem} — see <span className="font-mono">deploy/hls-nginx/README.md</span>.
            </AlertDescription>
          </Alert>
        )}
        {view && view.configured && view.packages.length === 0 && (
          <Alert>
            <AlertTitle>No packages yet</AlertTitle>
            <AlertDescription>
              No <span className="font-mono">master.m3u8</span> under <span className="font-mono">{view.mediaRoot}</span>. Package a title into the library first.
            </AlertDescription>
          </Alert>
        )}
        {view && view.configured && view.packages.length > 0 && (
          <PlaybackPanels view={view} pkg={pkg} onSelect={setSelected} />
        )}
      </Page.Body>
    </Page>
  );
}

function PlaybackPanels({ view, pkg, onSelect }: { view: PlaybackView; pkg: PlaybackPackageView | null; onSelect(path: string): void }) {
  const [link, setLink] = useState<PlaybackLinkView | null>(null);
  const [log, setLog] = useState<LogEntry[]>([]);
  const [checks, setChecks] = useState<PlaybackCheckView[] | null>(null);
  const [checking, setChecking] = useState(false);
  const onLog = useCallback((update: (log: LogEntry[]) => LogEntry[]) => setLog(update), []);

  useEffect(() => {
    setLink(null);
    setChecks(null);
    setLog([]);
  }, [pkg?.path]);

  async function runChecks() {
    if (!pkg) return;
    setChecking(true);
    try {
      setChecks(unwrap(await api.POST("/api/playback/checks", { body: { path: pkg.path } })));
    } catch (e) {
      toast.error(e instanceof Error ? e.message : String(e));
    } finally {
      setChecking(false);
    }
  }

  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,22rem)_minmax(0,1fr)]">
      <Card>
        <CardHeader>
          <CardTitle>Link</CardTitle>
          <CardDescription>
            Signed by this server for <span className="font-mono">{view.baseUrl}</span>; nginx signs everything below it.
          </CardDescription>
        </CardHeader>
        <CardContent>
          <LinkForm
            key={pkg?.path}
            view={view}
            pkg={pkg}
            onSelect={onSelect}
            onLink={(l) => {
              setLog([]);
              setLink(l);
            }}
          />
          {link && <LinkResult link={link} />}
        </CardContent>
      </Card>
      <div className="flex min-w-0 flex-col gap-4">
        <Card>
          <CardHeader>
            <CardTitle>Player</CardTitle>
            <CardDescription>hls.js, fetching every URL from nginx as a browser would.</CardDescription>
          </CardHeader>
          <CardContent className="flex flex-col gap-3">
            {link ? (
              <Player url={link.url} onLog={onLog} />
            ) : (
              <div className="flex aspect-video w-full items-center justify-center rounded-md border border-dashed text-sm text-muted-foreground">
                Get a link to play
              </div>
            )}
            <EventLog log={log} />
          </CardContent>
        </Card>
        <Card>
          <CardHeader className="flex flex-row items-start justify-between gap-3">
            <div className="grid gap-1.5">
              <CardTitle>Security checks</CardTitle>
              <CardDescription>The server asks nginx for this package as a player and as an attacker would.</CardDescription>
            </div>
            <Button variant="outline" size="sm" disabled={!pkg || checking} onClick={() => void runChecks()}>
              {checking ? <Spinner /> : <ShieldCheck />}
              Run checks
            </Button>
          </CardHeader>
          <CardContent>{checks ? <ChecksTable rows={checks} /> : <p className="text-sm text-muted-foreground">Not run yet.</p>}</CardContent>
        </Card>
      </div>
    </div>
  );
}

function LinkForm({
  view,
  pkg,
  onSelect,
  onLink,
}: {
  view: PlaybackView;
  pkg: PlaybackPackageView | null;
  onSelect(path: string): void;
  onLink(link: PlaybackLinkView): void;
}) {
  const options = useMemo(() => lifetimes(view.maxTtlSeconds), [view.maxTtlSeconds]);
  const [contentId, setContentId] = useState("");
  const [ttl, setTtl] = useState(String(options.find((o) => o.value === view.defaultTtlSeconds)?.value ?? options[0]?.value ?? view.defaultTtlSeconds));
  const [ip, setIp] = useState("");
  const [busy, setBusy] = useState(false);

  async function getLink() {
    if (!pkg) return;
    setBusy(true);
    try {
      onLink(
        unwrap(
          await api.POST("/api/playback/links", {
            body: { path: pkg.path, contentId: contentId.trim() || null, ttlSeconds: Number(ttl), ip: ip.trim() || null },
          }),
        ),
      );
    } catch (e) {
      toast.error(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <form
      className="flex flex-col gap-4"
      onSubmit={(e) => {
        e.preventDefault();
        void getLink();
      }}
    >
      <Field>
        <FieldLabel>Package</FieldLabel>
        <PackagePicker packages={view.packages} value={pkg} onSelect={onSelect} />
      </Field>
      <Field>
        <FieldLabel htmlFor="playback-content-id">Content id</FieldLabel>
        <Input
          id="playback-content-id"
          className="font-mono"
          value={contentId}
          placeholder={pkg?.contentId}
          maxLength={64}
          onChange={(e) => setContentId(e.target.value)}
        />
        <FieldDescription>
          In the URL: <span className="font-mono">/{pkg?.prefix ?? "v"}/{contentId.trim() || pkg?.contentId}/master/…</span>
        </FieldDescription>
      </Field>
      <Field>
        <FieldLabel>Works for</FieldLabel>
        <Select value={ttl} onValueChange={setTtl}>
          <SelectTrigger className="w-full" aria-label="Works for">
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {options.map((o) => (
              <SelectItem key={o.value} value={String(o.value)}>
                {o.label}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      </Field>
      <Field>
        <FieldLabel htmlFor="playback-ip">Only from address</FieldLabel>
        <Input id="playback-ip" className="font-mono" value={ip} placeholder="any" onChange={(e) => setIp(e.target.value)} />
        <FieldDescription>The client address as nginx sees it (behind Docker Desktop, the gateway's).</FieldDescription>
      </Field>
      <Button type="submit" disabled={!pkg || busy}>
        {busy ? <Spinner /> : <Play />}
        Get link and play
      </Button>
    </form>
  );
}

function PackagePicker({ packages, value, onSelect }: { packages: PlaybackPackageView[]; value: PlaybackPackageView | null; onSelect(path: string): void }) {
  const [open, setOpen] = useState(false);
  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <Button variant="outline" role="combobox" aria-expanded={open} aria-label="Package" className="w-full justify-between font-normal">
          <span className="truncate">{value ? value.title : "Choose a package"}</span>
          <ChevronsUpDown className="opacity-50" />
        </Button>
      </PopoverTrigger>
      <PopoverContent align="start" className="w-(--radix-popover-trigger-width) min-w-72 p-0">
        <Command>
          <CommandInput placeholder="Search packages" />
          <CommandList>
            <CommandEmpty>No package matches.</CommandEmpty>
            <CommandGroup>
              {packages.map((p) => (
                <CommandItem
                  key={p.path}
                  value={p.path}
                  keywords={[p.title]}
                  onSelect={() => {
                    onSelect(p.path);
                    setOpen(false);
                  }}
                >
                  <Check className={cn(value?.path === p.path ? "opacity-100" : "opacity-0")} />
                  <span className="grid min-w-0 flex-1">
                    <span className="truncate">{p.title}</span>
                    <span className="truncate text-xs text-muted-foreground">{p.path}</span>
                  </span>
                  <Badge variant="outline">{p.prefix}</Badge>
                  {p.encrypted && <Lock aria-label="encrypted" />}
                </CommandItem>
              ))}
            </CommandGroup>
          </CommandList>
        </Command>
      </PopoverContent>
    </Popover>
  );
}

function LinkResult({ link }: { link: PlaybackLinkView }) {
  return (
    <div className="mt-4 flex flex-col gap-2 border-t pt-4">
      <InputGroup>
        <InputGroupAddon>
          <Link2 />
        </InputGroupAddon>
        <InputGroupInput readOnly value={link.url} aria-label="Master link" className="font-mono text-xs" onFocus={(e) => e.currentTarget.select()} />
        <InputGroupAddon align="inline-end">
          <InputGroupButton
            size="icon-xs"
            aria-label="Copy the link"
            onClick={() => void navigator.clipboard.writeText(link.url).then(() => toast.success("Link copied"))}
          >
            <Copy />
          </InputGroupButton>
        </InputGroupAddon>
      </InputGroup>
      <p className="text-xs text-muted-foreground">
        Works until {dateTime(link.expiresAt)}
        {link.ip ? `, from ${link.ip} only` : ", from any address"}
        {link.encrypted ? "; segments are encrypted" : ""}.
      </p>
    </div>
  );
}

const LOG_STYLE: Record<LogEntry["kind"], string> = {
  info: "text-foreground",
  key: "text-success",
  fragment: "text-muted-foreground",
  warning: "text-warning",
  error: "text-destructive",
};

function EventLog({ log }: { log: LogEntry[] }) {
  return (
    <ScrollArea className="h-40 rounded-md border bg-muted/30">
      <ol className="p-2 font-mono text-xs" aria-label="Player events">
        {log.length === 0 && <li className="text-muted-foreground">No events yet.</li>}
        {log.map((e, i) => (
          <li key={i} className={cn("flex gap-3", LOG_STYLE[e.kind])}>
            <span className="w-14 shrink-0 text-right tabular-nums text-muted-foreground">{(e.at / 1000).toFixed(1)}s</span>
            <span>
              {e.text}
              {e.count && e.count > 1 ? ` ×${e.count}` : ""}
            </span>
          </li>
        ))}
      </ol>
    </ScrollArea>
  );
}

export function ChecksTable({ rows }: { rows: PlaybackCheckView[] }) {
  const failed = rows.filter((r) => !r.passed).length;
  return (
    <div className="flex flex-col gap-3">
      <p className={cn("text-sm font-medium", failed ? "text-destructive" : "text-success")}>
        {failed ? `${failed} of ${rows.length} checks failed` : `All ${rows.length} checks passed`}
      </p>
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>Request</TableHead>
            <TableHead className="hidden sm:table-cell">Expected</TableHead>
            <TableHead>Got</TableHead>
            <TableHead className="hidden md:table-cell">Detail</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {rows.map((r) => (
            <TableRow key={r.name}>
              <TableCell className="whitespace-normal">
                <span className="flex items-center gap-2">
                  <Badge variant={r.passed ? "secondary" : "destructive"}>{r.passed ? "Pass" : "Fail"}</Badge>
                  {r.name}
                </span>
              </TableCell>
              <TableCell className="hidden font-mono text-xs sm:table-cell">{r.expected}</TableCell>
              <TableCell className="font-mono text-xs">{r.actual}</TableCell>
              <TableCell className="hidden whitespace-normal text-xs text-muted-foreground md:table-cell">{r.detail}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}
