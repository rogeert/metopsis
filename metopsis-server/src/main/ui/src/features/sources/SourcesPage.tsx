import { FolderSearch } from "lucide-react";
import { useEffect, useState } from "react";
import { useNavigate, useSearchParams } from "react-router";
import { api, unwrap } from "@/api/client";
import type { LibraryView } from "@/api/types";
import { Page } from "@/components/page";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Empty, EmptyContent, EmptyDescription, EmptyHeader, EmptyMedia, EmptyTitle } from "@/components/ui/empty";
import { Skeleton } from "@/components/ui/skeleton";
import { join } from "./plan";
import { SourceBrowser } from "./SourceBrowser";

const EXAMPLE = `metopsis:
  server:
    sources:
      - name: inbox
        path: D:/Media/inbox
    library:
      root: D:/Media/library`;

/**
 * Sources: the server's source folders, to pick a file from. A file opens in the job builder,
 * which reads its tracks and makes jobs of the ones picked. The folder is in the URL
 * (`?root=&dir=`), so a link opens the same folder.
 */
export function SourcesPage() {
  const [library, setLibrary] = useState<LibraryView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [params, setParams] = useSearchParams();
  const navigate = useNavigate();

  useEffect(() => {
    api
      .GET("/api/library")
      .then((r) => setLibrary(unwrap(r)))
      .catch((e: unknown) => setError(e instanceof Error ? e.message : String(e)));
  }, []);

  const roots = library?.sources ?? [];
  const root = roots.find((r) => r.name === params.get("root")) ?? roots[0];
  const dir = params.get("dir") ?? "";
  const go = (next: { root?: string; dir: string }) =>
    setParams((p) => {
      const n = new URLSearchParams(p);
      if (next.root !== undefined) n.set("root", next.root);
      n.set("dir", next.dir);
      return n;
    });

  return (
    <Page>
      <Page.Header crumbs={[{ label: "Sources" }]} />
      {error ? (
        <Page.Body width="max-w-3xl">
          <Alert variant="destructive">
            <AlertTitle>Cannot read the server's source folders</AlertTitle>
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        </Page.Body>
      ) : !library ? (
        <Page.Body width="max-w-3xl">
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
                The server browses only the folders it is told to. Add them to its <code className="font-mono">application.yaml</code> (and a library root, so outputs go to a
                movie or episode folder), then restart it.
              </EmptyDescription>
            </EmptyHeader>
            <EmptyContent>
              <pre className="w-full overflow-x-auto rounded-md bg-muted p-3 text-left font-mono text-xs">{EXAMPLE}</pre>
            </EmptyContent>
          </Empty>
        </Page.Body>
      ) : (
        <Page.Body scroll={false} className="mx-auto flex min-h-0 w-full max-w-3xl flex-col p-4 md:p-6">
          <p className="mb-3 shrink-0 text-sm text-muted-foreground">Pick a file: the job builder reads its tracks, and you choose what to make of them.</p>
          <div className="min-h-0 flex-1 overflow-hidden rounded-lg border">
            <SourceBrowser
              roots={roots}
              root={root.name}
              folder={dir}
              selected={null}
              onRoot={(r) => go({ root: r, dir: "" })}
              onFolder={(d) => go({ root: root.name, dir: d })}
              onFile={(f) => navigate(`/submit?source=${encodeURIComponent(join(root.path, f))}`)}
            />
          </div>
        </Page.Body>
      )}
    </Page>
  );
}
