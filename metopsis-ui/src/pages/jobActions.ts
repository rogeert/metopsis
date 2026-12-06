import { toast } from "sonner";
import { api, unwrap } from "@/api/client";

/** Cancelling from the jobs table and the board: the result as a toast. */

export async function cancelJobs(ids: string[]) {
  const results = await Promise.allSettled(
    ids.map(async (id) => unwrap(await api.POST("/api/jobs/{id}/cancel", { params: { path: { id } } }))),
  );
  const failed = results.filter((r) => r.status === "rejected").length;
  if (failed > 0) toast.error(`${failed} of ${ids.length} could not be cancelled`);
  else toast.success(ids.length === 1 ? "Cancellation requested" : `Cancellation requested for ${ids.length} jobs`);
}

export async function cancelGroup(group: string) {
  try {
    const result = unwrap(await api.POST("/api/groups/{group}/cancel", { params: { path: { group } } }));
    toast.success(`${result.cancelled} jobs of ${group} cancelled`);
  } catch (error) {
    toast.error(error instanceof Error ? error.message : String(error));
  }
}
