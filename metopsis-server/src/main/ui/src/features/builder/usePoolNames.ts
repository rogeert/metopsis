import { useEffect, useState } from "react";
import { api } from "@/api/client";
import type { Option } from "@/components/form";

let cached: Promise<Option[]> | null = null;

/** The server's pools, as choices: a job naming a pool the server lacks is rejected at submit. */
export function usePoolOptions(): Option[] {
  const [pools, setPools] = useState<Option[]>([]);
  useEffect(() => {
    cached ??= api
      .GET("/api/pools")
      .then(({ data }) => (data ?? []).map((p) => ({ value: p.name, label: `${p.name} (${p.capacity} at once)` })))
      .catch(() => {
        cached = null;
        return [];
      });
    let live = true;
    void cached.then((p) => live && setPools(p));
    return () => {
      live = false;
    };
  }, []);
  return pools;
}
