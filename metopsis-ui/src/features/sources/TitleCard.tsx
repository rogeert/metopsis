import { Clapperboard, FolderCog, Tv } from "lucide-react";
import { useEffect, useId, useState } from "react";
import { api } from "@/api/client";
import type { FolderRequest, LibraryView, PlacementRequest, PlacementView, SourceView, TitleView } from "@/api/types";
import { Disclosure, Segmented } from "@/components/form";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, FieldDescription, FieldError, FieldLabel } from "@/components/ui/field";
import { Input } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/skeleton";
import { type Destination, join } from "./plan";

export type Mode = "MOVIE" | "EPISODE" | "CUSTOM";

/** What the user says the source is, as typed (numbers are text until they are valid). */
export interface TitleDraft {
  mode: Mode;
  title: string;
  year: string;
  show: string;
  season: string;
  episode: string;
  folderTemplate: string;
  fileTemplate: string;
  customFolder: string;
  customName: string;
}

function stem(file: string): string {
  const name = file.split(/[\\/]/).at(-1) ?? file;
  return name.includes(".") ? name.slice(0, name.lastIndexOf(".")) : name;
}

function folderOf(file: string): string {
  const i = Math.max(file.lastIndexOf("/"), file.lastIndexOf("\\"));
  return i > 0 ? file.slice(0, i) : file;
}

/** The draft for a freshly probed source: its guessed title, else a movie named after the file. */
export function initialDraft(source: SourceView, library: LibraryView): TitleDraft {
  const t = source.title;
  const mode: Mode = !library.root ? "CUSTOM" : (t?.kind ?? "MOVIE");
  return {
    mode,
    title: t?.title ?? (t ? "" : stem(source.file)),
    year: t?.year ? String(t.year) : "",
    show: t?.show ?? "",
    season: t?.season != null ? String(t.season) : "",
    episode: t?.episode != null ? String(t.episode) : "",
    folderTemplate: "",
    fileTemplate: "",
    customFolder: join(folderOf(source.file), stem(source.file)),
    customName: stem(source.file),
  };
}

const int = (s: string) => (/^\d+$/.test(s.trim()) ? Number(s.trim()) : null);

/** The title the draft describes, or the first thing missing from it. */
export function titleOf(d: TitleDraft): { title: TitleView } | { missing: keyof TitleDraft; message: string } | null {
  if (d.mode === "CUSTOM") return null;
  const year = d.year.trim() ? int(d.year) : null;
  if (d.year.trim() && (year === null || year < 1870 || year > 2999)) return { missing: "year", message: "A year such as 2016" };
  if (d.mode === "MOVIE") {
    if (!d.title.trim()) return { missing: "title", message: "The movie needs a title" };
    return { title: { kind: "MOVIE", title: d.title.trim(), year, show: null, season: null, episode: null } };
  }
  if (!d.show.trim()) return { missing: "show", message: "The episode needs its show" };
  const season = int(d.season);
  const episode = int(d.episode);
  if (season === null) return { missing: "season", message: "A season number (0 for specials)" };
  if (episode === null || episode < 1) return { missing: "episode", message: "An episode number from 1" };
  return { title: { kind: "EPISODE", title: d.title.trim() || null, year, show: d.show.trim(), season, episode } };
}

interface PlacementProblem {
  field?: string;
  detail?: string;
  position?: number;
}

/** The request the draft makes: a title to place, or a folder typed by hand to inspect. */
function requestOf(draft: TitleDraft): string | null {
  if (draft.mode === "CUSTOM") {
    const folder = draft.customFolder.trim();
    return folder ? JSON.stringify(["inspect", { folder, fileName: draft.customName.trim() || "output" }]) : null;
  }
  const title = titleOf(draft);
  if (!title || !("title" in title)) return null;
  return JSON.stringify([
    "place",
    { title: title.title, folderTemplate: draft.folderTemplate.trim() || null, fileTemplate: draft.fileTemplate.trim() || null },
  ]);
}

/**
 * Where the outputs of the draft's title go, and what is there already: placed by the server (its
 * templates, or this job's) once the draft is complete, or the folder the user typed, inspected by
 * the server (an existing package must not be packaged over by mistake). A reply belongs to the
 * request it answered: while the draft has changed since, there is no destination, so a batch is
 * never made for the previous title.
 */
export function useDestination(draft: TitleDraft): {
  destination: Destination | null;
  placement: PlacementView | null;
  problem: PlacementProblem | null;
  loading: boolean;
} {
  const [reply, setReply] = useState<{ request: string; placement: PlacementView | null; problem: PlacementProblem | null } | null>(null);
  const request = requestOf(draft);

  useEffect(() => {
    if (!request) return;
    let current = true;
    const timer = setTimeout(() => {
      const [kind, body] = JSON.parse(request) as ["place", PlacementRequest] | ["inspect", FolderRequest];
      const call = kind === "place" ? api.POST("/api/library:place", { body: body as PlacementRequest }) : api.POST("/api/library:inspect", { body: body as FolderRequest });
      void call
        .then(({ data, error }) => {
          if (!current) return;
          const problem = data ? null : ((error as PlacementProblem | undefined) ?? { detail: "The server could not place the title" });
          setReply({ request, placement: data ?? null, problem });
        })
        .catch((e: unknown) => current && setReply({ request, placement: null, problem: { detail: e instanceof Error ? e.message : String(e) } }));
    }, 250);
    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [request]);

  const answered = request !== null && reply?.request === request;
  const placement = answered ? reply.placement : null;
  const destination = placement
    ? {
        folder: placement.folder,
        packageFolder: placement.packageFolder,
        fileName: placement.fileName,
        packageExists: placement.packageExists,
        tracks: placement.tracks,
        files: placement.files,
      }
    : null;
  return { destination, placement, problem: answered ? reply.problem : null, loading: request !== null && !answered };
}

const MODES = [
  { value: "MOVIE", label: <span className="inline-flex items-center gap-1.5"><Clapperboard className="size-4" />Movie</span>, description: "Placed by the movie layout" },
  { value: "EPISODE", label: <span className="inline-flex items-center gap-1.5"><Tv className="size-4" />Episode</span>, description: "Placed by the episode layout" },
  { value: "CUSTOM", label: <span className="inline-flex items-center gap-1.5"><FolderCog className="size-4" />Other folder</span>, description: "Choose the output folder yourself" },
];

/** What the source is (guessed, editable), and where its outputs go. */
export function TitleCard({
  source,
  library,
  draft,
  onChange,
  state,
}: {
  source: SourceView;
  library: LibraryView;
  draft: TitleDraft;
  onChange(draft: TitleDraft): void;
  state: ReturnType<typeof useDestination>;
}) {
  const set = (patch: Partial<TitleDraft>) => onChange({ ...draft, ...patch });
  const check = titleOf(draft);
  const missing = check && "missing" in check ? check : null;
  const fieldError = (field: string) => (state.problem?.field === field ? state.problem.detail : undefined);
  const kind = draft.mode === "EPISODE" ? "episode" : "movie";
  const defaults = library.templates;

  return (
    <Card>
      <CardHeader>
        <CardTitle>What it is</CardTitle>
        <CardDescription>
          {source.title ? "Guessed from the file and folder names: correct it if needed." : "The name did not say: tell Metopsis what this is."}
        </CardDescription>
      </CardHeader>
      <CardContent className="@container grid gap-4">
        <Segmented
          label="Kind"
          value={draft.mode}
          options={library.root ? MODES : MODES.filter((m) => m.value === "CUSTOM")}
          onChange={(v) => set({ mode: v as Mode })}
        />
        {draft.mode === "MOVIE" && (
          <div className="grid grid-cols-[1fr_6rem] gap-3 @md:grid-cols-[1fr_8rem]">
            <TextField label="Title" value={draft.title} onChange={(title) => set({ title })} error={missing?.missing === "title" ? missing.message : fieldError("title")} />
            <TextField label="Year" value={draft.year} onChange={(year) => set({ year })} inputMode="numeric" placeholder="Optional" error={missing?.missing === "year" ? missing.message : undefined} />
          </div>
        )}
        {draft.mode === "EPISODE" && (
          <div className="grid grid-cols-3 gap-3 @md:grid-cols-[1fr_6rem_6rem_6rem]">
            <TextField label="Show" className="col-span-3 @md:col-span-1" value={draft.show} onChange={(show) => set({ show })} error={missing?.missing === "show" ? missing.message : fieldError("title")} />
            <TextField label="Year" value={draft.year} onChange={(year) => set({ year })} inputMode="numeric" placeholder="Optional" error={missing?.missing === "year" ? missing.message : undefined} />
            <TextField label="Season" value={draft.season} onChange={(season) => set({ season })} inputMode="numeric" error={missing?.missing === "season" ? missing.message : undefined} />
            <TextField label="Episode" value={draft.episode} onChange={(episode) => set({ episode })} inputMode="numeric" error={missing?.missing === "episode" ? missing.message : undefined} />
            <TextField label="Episode title" value={draft.title} onChange={(title) => set({ title })} placeholder="Optional" className="col-span-3 @md:col-span-4" />
          </div>
        )}
        {draft.mode === "CUSTOM" && (
          <div className="grid gap-3">
            {!library.root && (
              <p className="text-sm text-muted-foreground">
                No library is configured on the server (<code className="font-mono text-xs">metopsis.server.library.root</code>): choose where the outputs go.
              </p>
            )}
            <TextField label="Output folder" mono value={draft.customFolder} onChange={(customFolder) => set({ customFolder })} error={fieldError("folder")} description="On the server. The HLS package goes in it, extracted files beside it." />
            <TextField label="File name" value={draft.customName} onChange={(customName) => set({ customName })} error={fieldError("fileName")} description="Extracted files are named after it: name.it.mka, name.en.srt." />
            <Placement state={state} />
          </div>
        )}
        {draft.mode !== "CUSTOM" && (
          <>
            <Placement state={state} />
            <Disclosure
              title="Layout for this job"
              summary={draft.folderTemplate || draft.fileTemplate ? "customized" : "the server's"}
              defaultOpen={!!draft.folderTemplate || !!draft.fileTemplate}
            >
              <TextField
                label="Folder"
                mono
                className="col-span-full"
                value={draft.folderTemplate}
                placeholder={draft.mode === "EPISODE" ? defaults.episodeFolder : defaults.movieFolder}
                onChange={(folderTemplate) => set({ folderTemplate })}
                error={fieldError("folderTemplate")}
                description={
                  draft.mode === "EPISODE"
                    ? "Under the library root. Fields: {show} {year} {season} {episode} {title}; {season:00} pads; [ ] is left out when a field in it is unknown."
                    : "Under the library root. Fields: {title} {year}; [ ] is left out when a field in it is unknown."
                }
              />
              <TextField
                label="File name"
                mono
                className="col-span-full"
                value={draft.fileTemplate}
                placeholder={draft.mode === "EPISODE" ? defaults.episodeFile : defaults.movieFile}
                onChange={(fileTemplate) => set({ fileTemplate })}
                error={fieldError("fileTemplate")}
                description={`Extracted files: <name>.<language>.<ext>. Empty: the server's ${kind} layout.`}
              />
              {(draft.folderTemplate || draft.fileTemplate) && (
                <Button variant="outline" size="sm" className="justify-self-start" onClick={() => set({ folderTemplate: "", fileTemplate: "" })}>
                  Use the server's layout
                </Button>
              )}
            </Disclosure>
          </>
        )}
      </CardContent>
    </Card>
  );
}

function Placement({ state }: { state: ReturnType<typeof useDestination> }) {
  const { placement, problem, loading } = state;
  if (problem && (problem.field === "library" || !problem.field)) {
    return <p className="text-sm text-destructive">{problem.detail}</p>;
  }
  if (!placement) return loading ? <Skeleton className="h-16 w-full" /> : null;
  return (
    <div className="grid gap-1.5 rounded-lg border bg-muted/30 p-3 text-sm" aria-live="polite">
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-muted-foreground">Goes to</span>
        <code className="min-w-0 break-all font-mono text-xs">{placement.relativeFolder || placement.folder}</code>
        {placement.packageExists ? (
          <Badge variant="secondary" title={placement.tracks.join(", ") || undefined}>
            package exists{placement.tracks.length ? ` · ${placement.tracks.length} tracks` : ""}
          </Badge>
        ) : (
          <Badge variant="outline">new</Badge>
        )}
        {placement.files.length > 0 && (
          <Badge variant="outline" title={placement.files.join("\n")}>
            {placement.files.length} {placement.files.length === 1 ? "file" : "files"} there
          </Badge>
        )}
      </div>
      <div className="grid gap-0.5 font-mono text-xs text-muted-foreground">
        <span className="break-all" title="The HLS package">{placement.packageFolder}</span>
        <span className="break-all" title="Extracted files">{join(placement.folder, `${placement.fileName}.<language>.<ext>`)}</span>
      </div>
    </div>
  );
}

function TextField({
  label,
  value,
  onChange,
  error,
  description,
  placeholder,
  inputMode,
  mono,
  className,
}: {
  label: string;
  value: string;
  onChange(value: string): void;
  error?: string;
  description?: string;
  placeholder?: string;
  inputMode?: "numeric";
  mono?: boolean;
  className?: string;
}) {
  const id = useId();
  return (
    <Field data-invalid={!!error || undefined} className={className}>
      <FieldLabel htmlFor={id}>{label}</FieldLabel>
      <Input
        id={id}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        placeholder={placeholder}
        inputMode={inputMode}
        aria-invalid={!!error || undefined}
        className={mono ? "font-mono text-xs" : undefined}
      />
      {error ? <FieldError>{error}</FieldError> : description ? <FieldDescription>{description}</FieldDescription> : null}
    </Field>
  );
}
