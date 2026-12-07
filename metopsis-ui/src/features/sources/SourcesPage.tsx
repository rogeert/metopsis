import { FolderSearch } from "lucide-react";
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router";
import { api, unwrap } from "@/api/client";
import type { LibraryView } from "@/api/types";
import { Page } from "@/components/page";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Empty, EmptyContent, EmptyDescription, EmptyHeader, EmptyMedia, EmptyTitle } from "@/components/ui/empty";
import { ScrollArea } from "@/components/ui/scroll-area";
import { Skeleton } from "@/components/ui/skeleton";
import { cn } from "@/lib/utils";
import { SourceBrowser } from "./SourceBrowser";
import { SourceInspector } from "./SourceInspector";

const EXAMPLE = `metopsis:
  server:
    sources:
      - name: inbox
        path: D:/Media/inbox
    library:
      root: D:/Media/library`;

/**
 * Sources: browse the server's source folders, inspect a file's streams, and make jobs of the ones
 * you pick. The folder and file are in the URL (`?root=&dir=&file=`), so a link opens the same file.
 */
export function SourcesPage() {
  const [library, setLibrary] = useState<LibraryView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [params, setParams] = useSearchParams();

  useEffect(() => {
    api
      .GET("/api/library")
      .then((r) => setLibrary(unwrap(r)))
      .catch((e: unknown) => setError(e instanceof Error ? e.message : String(e)));
  }, []);

  const roots = library?.sources ?? [];
  const root = roots.find((r) => r.name === params.get("root"))?.name ?? roots[0]?.name ?? null;
  const dir = params.get("dir") ?? "";
  const file = params.get("file");
  const go = (next: { root?: string; dir?: string; file?: string | null }) =>
    setParams((p) => {
      const n = new URLSearchParams(p);
      if (next.root !== undefined) n.set("root", next.root);
      if (next.dir !== undefined) n.set("dir", next.dir);
      if (next.file === null) n.delete("file");
      else if (next.file !== undefined) n.set("file", next.file);
      return n;
    });

  return (
    <Page>
      <Page.Header crumbs={[{ label: "Sources", to: "/sources" }, ...(file ? [{ label: file.split("/").at(-1) ?? file }] : [])]} />
      {error ? (
        <Page.Body width="max-w-3xl">
          <Alert variant="destructive">
            <AlertTitle>Cannot read the server's library settings</AlertTitle>
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        </Page.Body>
      ) : !library ? (
        <Page.Body>
          <Skeleton className="h-96 w-full" />
        </Page.Body>
      ) : !root ? (
        <Page.Body width="max-w-3xl">
          <Empty className="border">
            <EmptyHeader>
              <EmptyMedia variant="icon">
                <FolderSearch />
              </EmptyMedia>
              <EmptyTitle>No source folders</EmptyTitle>
              <EmptyDescription>
                The server browses only the folders it is told to. Add them to its <code className="font-mono">application.yaml</code> (and a library root, for movie and episode layouts), then restart it.
              </EmptyDescription>
            </EmptyHeader>
            <EmptyContent>
              <pre className="w-full overflow-x-auto rounded-md bg-muted p-3 text-left font-mono text-xs">{EXAMPLE}</pre>
            </EmptyContent>
          </Empty>
        </Page.Body>
      ) : (
        <Page.Body scroll={false} className="grid min-h-0 md:grid-cols-[minmax(16rem,22rem)_1fr]">
          <aside className={cn("min-h-0 border-r max-md:border-r-0", file && "max-md:hidden")} aria-label="Source folders">
            <SourceBrowser
              roots={roots}
              root={root}
              folder={dir}
              selected={file}
              onRoot={(r) => go({ root: r, dir: "", file: null })}
              onFolder={(d) => go({ root, dir: d })}
              onFile={(f) => go({ root, file: f })}
            />
          </aside>
          <ScrollArea className={cn("min-h-0", !file && "max-md:hidden")}>
            {file ? (
              <SourceInspector library={library} root={root} path={file} onBack={() => go({ file: null })} />
            ) : (
              <Empty className="m-6">
                <EmptyHeader>
                  <EmptyMedia variant="icon">
                    <FolderSearch />
                  </EmptyMedia>
                  <EmptyTitle>Pick a file</EmptyTitle>
                  <EmptyDescription>
                    Its video, audio and subtitle streams are listed here: package any of them for streaming, or extract them to files, each as a job of its own.
                  </EmptyDescription>
                </EmptyHeader>
              </Empty>
            )}
          </ScrollArea>
        </Page.Body>
      )}
    </Page>
  );
}
