import { useEffect, useState } from "react";
import { api, describeError } from "@/api/client";
import type { SourceView } from "@/api/types";

/**
 * The tracks of a file on the server, by its absolute path (`GET /api/sources:probe`): the
 * server answers only for files inside its source folders. One probe per file per page load; a
 * failure is not kept, so a file that appears later is read then.
 */
const probes = new Map<string, Promise<SourceView>>();

export function probeFile(file: string): Promise<SourceView> {
  let probe = probes.get(file);
  if (!probe) {
    probe = api.GET("/api/sources:probe", { params: { query: { file } } }).then(({ data, error, response }) => {
      if (!data) throw new Error(describeError(error, response));
      return data;
    });
    probes.set(file, probe);
    probe.catch(() => probes.delete(file));
  }
  return probe;
}

export interface Probed {
  source: SourceView | null;
  error: string | null;
  loading: boolean;
}

/** The probe of `file`, or nothing while it is null. */
export function useSourceProbe(file: string | null): Probed {
  const [state, setState] = useState<{ file: string | null; source: SourceView | null; error: string | null }>({ file: null, source: null, error: null });
  useEffect(() => {
    if (!file) return;
    let current = true;
    probeFile(file).then(
      (source) => current && setState({ file, source, error: null }),
      (e: unknown) => current && setState({ file, source: null, error: e instanceof Error ? e.message : String(e) }),
    );
    return () => {
      current = false;
    };
  }, [file]);
  const answered = file !== null && state.file === file;
  return { source: answered ? state.source : null, error: answered ? state.error : null, loading: file !== null && !answered };
}

/** An absolute path on the server: `/media/x.mkv`, `D:\Media\x.mkv`, `D:/Media/x.mkv`. */
export function isAbsolutePath(path: string): boolean {
  return path.startsWith("/") || /^[A-Za-z]:[\\/]/.test(path) || path.startsWith("\\\\");
}
