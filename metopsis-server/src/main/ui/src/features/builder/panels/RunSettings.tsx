import { Bound, useBound } from "../bound";
import { isObject } from "../model/jobFile";
import { usePoolOptions } from "../usePoolNames";

/**
 * How a job runs: pool, priority, timeout, retries. The same fields for the file's defaults and
 * for one job (inside a {@link Bound.Scope}).
 */
export function RunSettings({ inherited }: { inherited?: boolean }) {
  const pools = usePoolOptions();
  const retry = useBound("retry");
  const from = inherited ? "From defaults" : "Server default";
  return (
    <>
      <Bound.Pick
        name="pool"
        label="Pool"
        options={pools}
        placeholder={inherited ? "From defaults" : "default (by task type)"}
        doc="Which permits the job takes. For an HLS job, the pool of its video encodes; unset, they go to the pool named after the hardware (cpu, nvenc)."
      />
      <Bound.Text name="priority" label="Priority" integer placeholder={inherited ? from : "50"} doc="0 to 1000; higher runs first. Waiting jobs gain priority over time." />
      <Bound.Text name="timeout" label="Timeout" placeholder={inherited ? from : "none"} mono doc="6h, 1h30m, 90m. The job fails (and may retry) past it." />
      {isObject(retry.value) ? (
        <Bound.Scope path={["retry"]}>
          <Bound.Text name="attempts" label="Attempts" integer placeholder="1" doc="Total attempts, the first included." />
          <Bound.Text name="backoff" label="Backoff" mono placeholder="30s" doc="Wait before the second attempt (30s by default); doubles each time, up to 10m." />
        </Bound.Scope>
      ) : (
        <Bound.Text name="retry" label="Attempts" integer placeholder={inherited ? from : "1"} doc="Total attempts, the first included: 3 = up to two retries." />
      )}
    </>
  );
}
