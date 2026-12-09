import { lazy, Suspense, useEffect, useState } from "react";
import { createBrowserRouter, Link, Navigate, RouterProvider } from "react-router";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Toaster } from "@/components/ui/sonner";
import { TooltipProvider } from "@/components/ui/tooltip";
import { AppShell } from "@/app/AppShell";
import { Skeleton } from "@/components/ui/skeleton";
import { JobsPage } from "@/pages/JobsPage";
import { completeLogin } from "@/auth/auth";

// Loaded on first visit: the graph (xyflow), the editor (CodeMirror) and the charts are most of
// the bundle, and the jobs list needs none of them
const JobDetailPage = lazy(() => import("@/pages/JobDetailPage").then((m) => ({ default: m.JobDetailPage })));
const BuilderPage = lazy(() => import("@/features/builder/BuilderPage").then((m) => ({ default: m.BuilderPage })));
const SourcesPage = lazy(() => import("@/features/sources/SourcesPage").then((m) => ({ default: m.SourcesPage })));
const PlaybackPage = lazy(() => import("@/features/playback/PlaybackPage").then((m) => ({ default: m.PlaybackPage })));
const PoolsPage = lazy(() => import("@/pages/PoolsPage").then((m) => ({ default: m.PoolsPage })));

function Loading() {
  return (
    <div className="p-4">
      <Skeleton className="h-40 w-full" />
    </div>
  );
}

/**
 * Finishes the login, then loads the target page afresh (not a router navigation): main.tsx
 * starts the event stream only on a normal page load, never on /callback.
 */
function CallbackPage() {
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    completeLogin()
      .then((path) => window.location.replace(path))
      .catch((e: unknown) => setError(e instanceof Error ? e.message : String(e)));
  }, []);
  return error ? (
    <div className="p-4">
      <Alert variant="destructive">
        <AlertTitle>Login failed</AlertTitle>
        <AlertDescription>
          {error}{" "}
          <a href="/" className="underline">
            Try again
          </a>
        </AlertDescription>
      </Alert>
    </div>
  ) : null;
}

function NotFound() {
  return (
    <div className="p-4 text-sm text-muted-foreground">
      Nothing here. <Link to="/jobs" className="underline">Go to the jobs</Link>
    </div>
  );
}

// Routes the server forwards to index.html: keep in sync with UiConfiguration.ROUTES
const router = createBrowserRouter([
  { path: "/callback", element: <CallbackPage /> },
  {
    element: <AppShell />,
    children: [
      { index: true, element: <Navigate to="/jobs" replace /> },
      { path: "jobs", element: <JobsPage /> },
      { path: "jobs/:id", element: <Suspense fallback={<Loading />}><JobDetailPage /></Suspense> },
      { path: "submit", element: <Suspense fallback={<Loading />}><BuilderPage /></Suspense> },
      { path: "sources", element: <Suspense fallback={<Loading />}><SourcesPage /></Suspense> },
      { path: "playback", element: <Suspense fallback={<Loading />}><PlaybackPage /></Suspense> },
      { path: "pools", element: <Suspense fallback={<Loading />}><PoolsPage /></Suspense> },
      { path: "*", element: <NotFound /> },
    ],
  },
]);

export function App() {
  return (
    <TooltipProvider delayDuration={350}>
      <RouterProvider router={router} />
      <Toaster richColors position="bottom-right" closeButton />
    </TooltipProvider>
  );
}
