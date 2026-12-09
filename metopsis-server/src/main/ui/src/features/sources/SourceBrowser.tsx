import { ChevronRight, File, FileAudio, FileVideo, Folder, FolderOpen, Captions, Search } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { api, unwrap } from "@/api/client";
import type { SourceEntryView, SourceListingView, SourceRootView } from "@/api/types";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { InputGroup, InputGroupAddon, InputGroupInput } from "@/components/ui/input-group";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { cn } from "@/lib/utils";

const ICONS = { DIRECTORY: Folder, VIDEO: FileVideo, AUDIO: FileAudio, SUBTITLE: Captions, OTHER: File } as const;

/** "1.4 GB" */
export function bytes(n: number | null | undefined): string {
  if (n == null) return "";
  const units = ["B", "KB", "MB", "GB", "TB"];
  let v = n;
  let u = 0;
  while (v >= 1000 && u < units.length - 1) {
    v /= 1000;
    u++;
  }
  return `${v >= 10 || u === 0 ? Math.round(v) : v.toFixed(1)} ${units[u]}`;
}

/**
 * The folders of a source root, one at a time: a breadcrumb up, folders and files below. Media
 * files open in the inspector; other files are listed, dimmed, so the folder looks as it does on
 * disk.
 */
export function SourceBrowser({
  roots,
  root,
  folder,
  selected,
  onRoot,
  onFolder,
  onFile,
}: {
  roots: readonly SourceRootView[];
  root: string;
  folder: string;
  selected: string | null;
  onRoot(name: string): void;
  onFolder(path: string): void;
  onFile(path: string): void;
}) {
  const [listing, setListing] = useState<SourceListingView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [filter, setFilter] = useState("");

  useEffect(() => {
    let current = true;
    setListing(null);
    setError(null);
    setFilter("");
    api
      .GET("/api/sources/{root}/entries", { params: { path: { root }, query: { path: folder } } })
      .then((r) => current && setListing(unwrap(r)))
      .catch((e: unknown) => current && setError(e instanceof Error ? e.message : String(e)));
    return () => {
      current = false;
    };
  }, [root, folder]);

  const entries = useMemo(() => {
    const words = filter.trim().toLowerCase();
    return (listing?.entries ?? []).filter((e) => !words || e.name.toLowerCase().includes(words));
  }, [listing, filter]);

  const segments = folder ? folder.split("/") : [];

  return (
    <div className="flex h-full min-h-0 flex-col">
      <div className="grid gap-2 border-b p-3">
        {roots.length > 1 && (
          <Select value={root} onValueChange={onRoot}>
            <SelectTrigger size="sm" className="w-full" aria-label="Source folder">
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              {roots.map((r) => (
                <SelectItem key={r.name} value={r.name}>
                  <FolderOpen className="text-muted-foreground" />
                  {r.name}
                  <span className="truncate font-mono text-xs text-muted-foreground">{r.path}</span>
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
        )}
        <nav aria-label="Folder" className="flex min-w-0 flex-wrap items-center gap-0.5 text-sm">
          <Button variant="ghost" size="sm" className="h-7 px-1.5 font-medium" onClick={() => onFolder("")}>
            {root}
          </Button>
          {segments.map((s, i) => (
            <span key={i} className="flex min-w-0 items-center gap-0.5">
              <ChevronRight className="size-3.5 shrink-0 text-muted-foreground" />
              <Button
                variant="ghost"
                size="sm"
                className={cn("h-7 max-w-48 truncate px-1.5", i === segments.length - 1 && "font-medium")}
                onClick={() => onFolder(segments.slice(0, i + 1).join("/"))}
              >
                {s}
              </Button>
            </span>
          ))}
        </nav>
        <InputGroup className="h-8">
          <InputGroupAddon>
            <Search />
          </InputGroupAddon>
          <InputGroupInput value={filter} onChange={(e) => setFilter(e.target.value)} placeholder="Filter this folder" aria-label="Filter this folder" />
        </InputGroup>
      </div>
      <ScrollArea className="min-h-0 flex-1">
        <div className="grid gap-0.5 p-2" role="list" aria-label="Folders and files">
          {error && (
            <Alert variant="destructive">
              <AlertTitle>Cannot open this folder</AlertTitle>
              <AlertDescription>{error}</AlertDescription>
            </Alert>
          )}
          {!listing && !error && Array.from({ length: 8 }, (_, i) => <Skeleton key={i} className="h-8 w-full" />)}
          {listing && entries.length === 0 && (
            <p className="px-2 py-6 text-center text-sm text-muted-foreground">{filter ? "Nothing matches the filter." : "This folder is empty."}</p>
          )}
          {entries.map((e) => (
            <EntryRow key={e.path} entry={e} selected={e.path === selected} onOpen={() => (e.kind === "DIRECTORY" ? onFolder(e.path) : onFile(e.path))} />
          ))}
          {listing?.truncated && (
            <p className="px-2 py-2 text-xs text-muted-foreground">Only the first {listing.entries.length} entries are listed: use the filter, or a sub-folder.</p>
          )}
        </div>
      </ScrollArea>
    </div>
  );
}

function EntryRow({ entry, selected, onOpen }: { entry: SourceEntryView; selected: boolean; onOpen(): void }) {
  const Icon = ICONS[entry.kind];
  const media = entry.kind !== "OTHER";
  return (
    <button
      type="button"
      role="listitem"
      onClick={onOpen}
      disabled={!media}
      aria-current={selected || undefined}
      title={media ? undefined : "Not a media file"}
      className={cn(
        "flex min-w-0 items-center gap-2 rounded-md px-2 py-1.5 text-left text-sm outline-none transition-colors",
        "hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-default disabled:opacity-50 disabled:hover:bg-transparent",
        selected && "bg-accent font-medium",
      )}
    >
      <Icon className={cn("size-4 shrink-0", entry.kind === "DIRECTORY" ? "text-primary" : "text-muted-foreground")} />
      <span className="min-w-0 flex-1 truncate">{entry.name}</span>
      {entry.kind !== "DIRECTORY" && <span className="num shrink-0 text-xs text-muted-foreground">{bytes(entry.size)}</span>}
    </button>
  );
}
