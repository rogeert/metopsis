import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "@/App";
import { api, unwrap } from "@/api/client";
import { accessToken, authEnabled, CALLBACK_PATH, initAuth, login, signInAgain } from "@/auth/auth";
import { startLiveJobs, SNAPSHOT_LIMIT } from "@/live/liveJobs";
import "@/lib/theme";
import { jobsStore } from "@/store/jobs";
import "@fontsource-variable/geist";
import "@fontsource-variable/geist-mono";
import "./index.css";

const root = createRoot(document.getElementById("root")!);

function fatal(message: string) {
  root.render(
    <div className="p-6 text-sm">
      <p className="font-medium">The Metopsis UI could not start.</p>
      <p className="mt-1 text-muted-foreground">{message}</p>
    </div>,
  );
}

async function start() {
  await initAuth();
  const onCallback = window.location.pathname === CALLBACK_PATH;
  if (authEnabled() && !onCallback && !(await accessToken())) {
    await login(); // leaves the page
    return;
  }
  if (!onCallback) {
    // one event stream for the whole app, for as long as the page lives
    startLiveJobs(jobsStore, {
      token: accessToken,
      async loadSnapshot() {
        const [newest, unfinished] = await Promise.all([
          api.GET("/api/jobs", { params: { query: { limit: SNAPSHOT_LIMIT } } }),
          api.GET("/api/jobs", { params: { query: { limit: SNAPSHOT_LIMIT, status: ["WAITING", "QUEUED", "RUNNING"] } } }),
        ]);
        return [...unwrap(newest), ...unwrap(unfinished)];
      },
      async loadJob(id) {
        const { data, response } = await api.GET("/api/jobs/{id}", { params: { path: { id } } });
        if (response.status === 404) return null;
        return unwrap({ data, response });
      },
      onUnauthorized: () => void signInAgain(),
    });
  }
  root.render(
    <StrictMode>
      <App />
    </StrictMode>,
  );
}

start().catch((error: unknown) => fatal(error instanceof Error ? error.message : String(error)));
