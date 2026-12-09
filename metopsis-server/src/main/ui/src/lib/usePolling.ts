import { useEffect, useRef } from "react";

/**
 * Runs `task` now and then every `ms`, but only while the tab is visible. For the two things with
 * no event stream (job logs and pools); job state never polls.
 */
export function usePolling(task: () => Promise<void> | void, ms: number, enabled = true): void {
  const latest = useRef(task);
  latest.current = task;
  useEffect(() => {
    if (!enabled) return;
    let timer: ReturnType<typeof setTimeout> | null = null;
    let cancelled = false;
    async function tick() {
      timer = null;
      if (document.visibilityState === "visible") {
        try {
          await latest.current();
        } catch {
          // the task shows its own errors; keep polling
        }
      }
      if (!cancelled) timer = setTimeout(tick, ms);
    }
    function onVisible() {
      if (document.visibilityState === "visible" && timer) {
        clearTimeout(timer);
        void tick();
      }
    }
    void tick();
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      cancelled = true;
      if (timer) clearTimeout(timer);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [ms, enabled]);
}
