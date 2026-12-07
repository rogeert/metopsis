import {
  ArrowLeft,
  ArrowRight,
  ChevronDown,
  CircleAlert,
  ClipboardCopy,
  ListTree,
  Columns2,
  Download,
  FilePlus2,
  FlaskConical,
  FolderOpen,
  MoreHorizontal,
  PanelLeft,
  PanelRight,
  Redo2,
  Send,
  TriangleAlert,
  Undo2,
} from "lucide-react";
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router";
import { useStore } from "zustand";
import { api } from "@/api/client";
import { useRegisterCommands } from "@/app/commands";
import { IconButton } from "@/components/form";
import { Page } from "@/components/page";
import { foldToLevel, unfoldAll, YamlEditor } from "@/components/YamlEditor";
import type { EditorView } from "@codemirror/view";
import { Alert, AlertDescription } from "@/components/ui/alert";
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
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { ResizableHandle, ResizablePanel, ResizablePanelGroup } from "@/components/ui/resizable";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Spinner } from "@/components/ui/spinner";
import { ToggleGroup, ToggleGroupItem } from "@/components/ui/toggle-group";
import { useIsMobile } from "@/hooks/use-mobile";
import { applyTemplate, copyText, download, newEmpty, openFile } from "./actions";
import type { Section } from "./model/problems";
import { TEMPLATES } from "./model/templates";
import { DefaultsPanel } from "./panels/DefaultsPanel";
import { FilePanel } from "./panels/FilePanel";
import { JobsPanel } from "./panels/JobsPanel";
import { ReviewPanel, useSubmit, useSubmitGate } from "./panels/ReviewPanel";
import { ProblemList } from "./Problems";
import { SECTIONS, sectionInfo } from "./sections";
import { builderHistory, redo, undo, useBuilder, type View } from "./store";
import { useSubmission } from "./submission";
import { useChecked } from "./useJobFile";

const PANELS: Record<Section, () => React.ReactElement> = {
  file: FilePanel,
  defaults: DefaultsPanel,
  jobs: JobsPanel,
  review: ReviewPanel,
};

/**
 * The job builder: forms and YAML edit the same text (comments kept), side by side or alone.
 * Its sections are in the app sidebar; Review & submit asks the server for a dry run.
 */
export function BuilderPage() {
  const narrow = useIsMobile();
  const stored = useBuilder((s) => s.view);
  const view: View = narrow && stored === "split" ? "form" : stored;
  const section = useBuilder((s) => s.section);
  // opened with a source file (from the Sources page): its tracks are in the jobs section
  const source = useSearchParams()[0].get("source");
  useEffect(() => {
    if (source) useBuilder.getState().setSection("jobs");
  }, [source]);
  useBuilderCommands();
  useBuilderShortcuts();
  return (
    <Page>
      <Page.Header crumbs={[{ label: "Job builder", to: "/submit" }, { label: sectionInfo(section).label }]}>
        <Page.Actions>
          <ViewToggle narrow={narrow} />
          <NewMenu />
          <ButtonGroup className="max-sm:hidden">
            <UndoRedo />
          </ButtonGroup>
          <MoreMenu />
          <SubmitButtons />
        </Page.Actions>
      </Page.Header>
      <Page.Body scroll={false} className="flex min-h-0 flex-col">
        {view === "form" && <FormsPane />}
        {view === "yaml" && <YamlPane />}
        {view === "split" && (
          <ResizablePanelGroup orientation="horizontal" className="min-h-0 flex-1">
            <ResizablePanel id="forms" defaultSize="58%" minSize="35%">
              <FormsPane />
            </ResizablePanel>
            <ResizableHandle withHandle />
            <ResizablePanel id="yaml" defaultSize="42%" minSize="25%" maxSize="65%">
              <YamlPane />
            </ResizablePanel>
          </ResizablePanelGroup>
        )}
        <StatusBar />
      </Page.Body>
    </Page>
  );
}

function ViewToggle({ narrow }: { narrow: boolean }) {
  const stored = useBuilder((s) => s.view);
  const setView = useBuilder((s) => s.setView);
  const shown = narrow && stored === "split" ? "form" : stored;
  return (
    <ToggleGroup type="single" variant="outline" size="sm" value={shown} onValueChange={(v) => v && setView(v as View)} aria-label="What to show">
      <ToggleGroupItem value="form" title="Forms only" aria-label="Forms only">
        <PanelLeft />
        <span className="max-lg:sr-only">Forms</span>
      </ToggleGroupItem>
      {!narrow && (
        <ToggleGroupItem value="split" title="Forms beside the YAML" aria-label="Forms and YAML">
          <Columns2 />
          <span className="max-lg:sr-only">Split</span>
        </ToggleGroupItem>
      )}
      <ToggleGroupItem value="yaml" title="YAML only" aria-label="YAML only">
        <PanelRight />
        <span className="max-lg:sr-only">YAML</span>
      </ToggleGroupItem>
    </ToggleGroup>
  );
}

function NewMenu() {
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="outline" size="sm">
          <FilePlus2 />
          <span className="max-md:sr-only">New</span>
          <ChevronDown className="opacity-60" />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-80">
        <DropdownMenuLabel className="text-xs text-muted-foreground">Start from (undo brings the current file back)</DropdownMenuLabel>
        {TEMPLATES.map((t) => (
          <DropdownMenuItem key={t.id} onSelect={() => applyTemplate(t.id)} className="flex-col items-start gap-0">
            <span className="font-medium">{t.title}</span>
            <span className="text-xs text-muted-foreground">{t.hint}</span>
          </DropdownMenuItem>
        ))}
        <DropdownMenuSeparator />
        <DropdownMenuItem onSelect={newEmpty} className="flex-col items-start gap-0">
          <span className="font-medium">Empty</span>
          <span className="text-xs text-muted-foreground">Just the header</span>
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}

function UndoRedo() {
  const canUndo = useStore(builderHistory, (s) => s.pastStates.length > 0);
  const canRedo = useStore(builderHistory, (s) => s.futureStates.length > 0);
  return (
    <>
      <IconButton label="Undo" shortcut="Ctrl+Z" variant="outline" onClick={undo} disabled={!canUndo}>
        <Undo2 />
      </IconButton>
      <IconButton label="Redo" shortcut="Ctrl+Shift+Z" variant="outline" onClick={redo} disabled={!canRedo}>
        <Redo2 />
      </IconButton>
    </>
  );
}

function MoreMenu() {
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <IconButton label="More">
          <MoreHorizontal />
        </IconButton>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        <DropdownMenuItem onSelect={openFile}>
          <FolderOpen />
          Open a YAML file
        </DropdownMenuItem>
        <DropdownMenuItem onSelect={download}>
          <Download />
          Download
        </DropdownMenuItem>
        <DropdownMenuItem onSelect={() => void copyText()}>
          <ClipboardCopy />
          Copy the YAML
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}

function SubmitButtons() {
  const busy = useSubmission((s) => s.busy);
  const { errors, blocked } = useSubmitGate();
  const submit = useSubmit();
  const review = () => {
    useBuilder.getState().setSection("review");
    void useSubmission.getState().dryRun();
  };
  return (
    <>
      <Button variant="outline" size="sm" onClick={review} disabled={busy !== null} title="Dry run (Ctrl+Enter)">
        {busy === "dry-run" ? <Spinner /> : <FlaskConical />}
        <span className="max-md:sr-only">Dry run</span>
      </Button>
      <Button size="sm" onClick={() => void submit()} disabled={busy !== null || blocked}
        title={blocked ? `Fix the ${errors} ${errors === 1 ? "error" : "errors"}, or run a dry run: the server may accept the file` : "Submit to the server"}>
        {busy === "submit" ? <Spinner /> : <Send />}
        <span className="max-md:sr-only">Submit</span>
      </Button>
    </>
  );
}

/** The forms of the current section, then back and on to the neighbouring sections. */
function FormsPane() {
  const section = useBuilder((s) => s.section);
  const { value } = useChecked();
  const Panel = PANELS[section];
  const info = sectionInfo(section);
  return (
    <ScrollArea className="h-full min-h-0 [&_[data-slot=scroll-area-viewport]>div]:!block" aria-label="Forms">
      <div className="@container mx-auto flex max-w-4xl flex-col gap-8 px-4 py-6 @2xl:px-6">
        <div className="grid gap-1">
          <h1 className="flex items-center gap-2 text-lg font-semibold tracking-tight">
            <info.icon className="size-5 text-muted-foreground" />
            {info.label}
          </h1>
          <p className="text-sm text-muted-foreground">{info.description}</p>
        </div>
        {value === null && (
          <Alert variant="destructive">
            <TriangleAlert />
            <AlertDescription>The YAML cannot be read right now: the forms show its last readable state and change nothing until it is fixed.</AlertDescription>
          </Alert>
        )}
        <Panel />
        <SectionNav />
      </div>
    </ScrollArea>
  );
}

function SectionNav() {
  const section = useBuilder((s) => s.section);
  const setSection = useBuilder((s) => s.setSection);
  const i = SECTIONS.findIndex((s) => s.id === section);
  const prev = SECTIONS[i - 1];
  const next = SECTIONS[i + 1];
  return (
    <nav aria-label="Sections" className="flex items-center justify-between gap-3 border-t pt-6">
      {prev ? (
        <Button variant="ghost" onClick={() => setSection(prev.id)}>
          <ArrowLeft />
          {prev.label}
        </Button>
      ) : (
        <span />
      )}
      {next && (
        <Button variant="outline" onClick={() => setSection(next.id)}>
          {next.label}
          <ArrowRight />
        </Button>
      )}
    </nav>
  );
}

let schemaRequest: Promise<object | null> | null = null;

/** The job-file JSON Schema the server serves, for completion and lint in the YAML pane. */
function useJobFileSchema(): object | null {
  const [schema, setSchema] = useState<object | null>(null);
  useEffect(() => {
    schemaRequest ??= api
      .GET("/api/schema/job-file", { parseAs: "json" })
      .then(({ data }) => (data as unknown as object | undefined) ?? null)
      .catch(() => (schemaRequest = null));
    let live = true;
    void schemaRequest.then((s) => live && setSchema(s));
    return () => {
      live = false;
    };
  }, []);
  return schema;
}

const FOLD_LEVELS = [
  "Fold every top-level key: defaults, variables, jobs",
  "Open the top-level keys and fold what is inside them: each job",
  "Open one more level: each job shows its keys, folded",
];

function YamlPane() {
  const text = useBuilder((s) => s.text);
  const setText = useBuilder((s) => s.setText);
  const reveal = useBuilder((s) => s.reveal);
  const schema = useJobFileSchema();
  const [view, setView] = useState<EditorView | null>(null);
  return (
    <section aria-label="YAML" className="flex h-full min-h-0 flex-col bg-background">
      <div className="flex h-9 shrink-0 items-center justify-end gap-2 border-b bg-card px-2">
        <ButtonGroup aria-label="Fold the YAML">
          {[1, 2, 3].map((n) => (
            <Button key={n} type="button" variant="outline" size="xs" title={FOLD_LEVELS[n - 1]} disabled={!view}
              onClick={() => view && foldToLevel(view, n)}>
              {n === 1 && <ListTree />}Level {n}
            </Button>
          ))}
          <Button type="button" variant="outline" size="xs" title="Open every folded block" disabled={!view}
            onClick={() => view && unfoldAll(view)}>
            Open all
          </Button>
        </ButtonGroup>
      </div>
      <div className="min-h-0 flex-1">
        <YamlEditor value={text} onChange={setText} schema={schema} reveal={reveal} onRevealed={clearReveal} onView={setView}
          className="h-full overflow-hidden" />
      </div>
    </section>
  );
}

/** Errors and warnings at a glance; the list opens above it. */
function StatusBar() {
  const { problems } = useChecked();
  const errors = problems.filter((p) => p.severity === "error").length;
  const warnings = problems.length - errors;
  const text = useBuilder((s) => s.text);
  return (
    <footer className="flex h-8 shrink-0 items-center gap-3 border-t px-3 text-xs text-muted-foreground">
      <Popover>
        <PopoverTrigger asChild>
          <Button
            variant="ghost"
            size="xs"
            className="gap-3 font-normal"
            disabled={problems.length === 0}
            aria-label={`${errors} ${errors === 1 ? "error" : "errors"}, ${warnings} ${warnings === 1 ? "warning" : "warnings"}: show the problems`}
          >
            <span className={errors ? "flex items-center gap-1 text-destructive" : "flex items-center gap-1"}>
              <CircleAlert />
              <span className="num">{errors}</span>
            </span>
            <span className={warnings ? "flex items-center gap-1 text-warning" : "flex items-center gap-1"}>
              <TriangleAlert />
              <span className="num">{warnings}</span>
            </span>
          </Button>
        </PopoverTrigger>
        <PopoverContent align="start" side="top" className="max-h-80 w-[28rem] overflow-auto p-2">
          <ProblemList problems={problems} />
        </PopoverContent>
      </Popover>
      <span className="ml-auto num">
        {text.split("\n").length - 1} lines · draft kept in this browser
      </span>
    </footer>
  );
}

const clearReveal = () => useBuilder.setState({ reveal: null });

function useBuilderCommands() {
  useRegisterCommands("builder", {
    heading: "Job builder",
    commands: [
      { id: "dry-run", label: "Dry run", icon: FlaskConical, shortcut: "Ctrl+Enter", run: () => {
        useBuilder.getState().setSection("review");
        void useSubmission.getState().dryRun();
      } },
      ...SECTIONS.map((s) => ({ id: `section-${s.id}`, label: `Show ${s.label}`, icon: s.icon, run: () => useBuilder.getState().setSection(s.id) })),
      { id: "view-form", label: "Forms only", icon: PanelLeft, run: () => useBuilder.getState().setView("form") },
      { id: "view-split", label: "Forms beside the YAML", icon: Columns2, run: () => useBuilder.getState().setView("split") },
      { id: "view-yaml", label: "YAML only", icon: PanelRight, run: () => useBuilder.getState().setView("yaml") },
      { id: "undo", label: "Undo", icon: Undo2, shortcut: "Ctrl+Z", run: undo },
      { id: "redo", label: "Redo", icon: Redo2, shortcut: "Ctrl+Shift+Z", run: redo },
      { id: "download", label: "Download the YAML", icon: Download, shortcut: "Ctrl+S", run: download },
      { id: "open", label: "Open a YAML file", icon: FolderOpen, run: openFile },
      { id: "copy", label: "Copy the YAML", icon: ClipboardCopy, run: () => void copyText() },
    ],
  });
  useRegisterCommands("templates", {
    heading: "New from a template",
    commands: [
      ...TEMPLATES.map((t) => ({ id: `template-${t.id}`, label: t.title, keywords: [t.hint], icon: FilePlus2, run: () => applyTemplate(t.id) })),
      { id: "template-empty", label: "Empty file", icon: FilePlus2, run: newEmpty },
    ],
  });
}

/** Whether a key press is for a text field or the YAML editor, which keep their own undo. */
function inTextEntry(target: EventTarget | null): boolean {
  const el = target as HTMLElement | null;
  return !!el && (el.isContentEditable || el.closest("input, textarea, select, .cm-editor") !== null);
}

function useBuilderShortcuts() {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (!(e.ctrlKey || e.metaKey)) return;
      const key = e.key.toLowerCase();
      if (key === "s") {
        e.preventDefault();
        download();
      } else if (key === "enter") {
        e.preventDefault();
        useBuilder.getState().setSection("review");
        void useSubmission.getState().dryRun();
      } else if ((key === "z" || key === "y") && !inTextEntry(e.target)) {
        e.preventDefault();
        if (key === "y" || e.shiftKey) redo();
        else undo();
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);
}
