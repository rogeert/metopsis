import { FlaskConical, Plus, Send, Trash2 } from "lucide-react";
import { useNavigate } from "react-router";
import { FormSection, IconButton } from "@/components/form";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Spinner } from "@/components/ui/spinner";
import { PlanPreview } from "../PlanPreview";
import { ProblemList } from "../Problems";
import { useBuilder } from "../store";
import { dryRunPassed, useSubmission } from "../submission";
import { useChecked } from "../useJobFile";

/**
 * Whether the file may be submitted: no error found in the browser, or a dry run of exactly this
 * text and these variables passed (the server is the authority when the two disagree).
 */
export function useSubmitGate() {
  const errors = useChecked().problems.filter((p) => p.severity === "error").length;
  const text = useBuilder((s) => s.text);
  const overrides = useBuilder((s) => s.overrides);
  const passed = useSubmission((s) => dryRunPassed(s, { text, overrides }));
  return { errors, passed, blocked: errors > 0 && !passed };
}

/** Submits and goes to the jobs of the group. */
export function useSubmit() {
  const navigate = useNavigate();
  return async () => {
    const result = await useSubmission.getState().submit();
    if (result) navigate(result.group ? `/jobs?group=${encodeURIComponent(result.group)}` : "/jobs");
  };
}

function Overrides() {
  const overrides = useBuilder((s) => s.overrides);
  const setOverrides = useBuilder((s) => s.setOverrides);
  const change = (i: number, patch: Partial<(typeof overrides)[number]>) => setOverrides(overrides.map((o, k) => (k === i ? { ...o, ...patch } : o)));
  return (
    <div className="col-span-full grid gap-1.5">
      {overrides.map((o, i) => (
        <div key={i} className="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)_auto] gap-1.5">
          <Input value={o.name} placeholder="name" aria-label={`Name of variable ${i + 1}`} className="font-mono text-xs" onChange={(e) => change(i, { name: e.target.value })} />
          <Input value={o.value} placeholder="value" aria-label={`Value of variable ${i + 1}`} className="font-mono text-xs" onChange={(e) => change(i, { value: e.target.value })} />
          <IconButton label={`Remove variable ${i + 1}`} onClick={() => setOverrides(overrides.filter((_, k) => k !== i))}>
            <Trash2 />
          </IconButton>
        </div>
      ))}
      <div>
        <Button variant="outline" size="sm" onClick={() => setOverrides([...overrides, { name: "", value: "" }])}>
          <Plus />
          Override a variable
        </Button>
      </div>
    </div>
  );
}

/** The last step: what is wrong, what the server would do, then submit. */
export function ReviewPanel() {
  const { problems } = useChecked();
  const { busy, plan, error } = useSubmission();
  const dryRun = useSubmission((s) => s.dryRun);
  const submit = useSubmit();
  const { errors, passed, blocked } = useSubmitGate();
  return (
    <>
      <FormSection>
        <FormSection.Header title="Problems" description="Found in the browser as you type. Click one to go to it." />
        <div className="min-w-0">
          <ProblemList problems={problems}>
            <ProblemList.Empty>Nothing to fix in the file.</ProblemList.Empty>
          </ProblemList>
        </div>
      </FormSection>
      <FormSection>
        <FormSection.Header title="Variables" description="Values for this submission only, over the file's vars (sent as ?var=name=value)." />
        <FormSection.Content>
          <Overrides />
        </FormSection.Content>
      </FormSection>
      <FormSection>
        <FormSection.Header
          title="Dry run"
          description="The server reads the file, probes every HLS input and plans the ladder. Nothing runs."
        >
          <FormSection.Aside>
            <Button variant="outline" size="sm" disabled={busy !== null} onClick={() => void dryRun()}>
              {busy === "dry-run" ? <Spinner /> : <FlaskConical />}
              Dry run
            </Button>
            <Button size="sm" disabled={busy !== null || blocked} onClick={() => void submit()}>
              {busy === "submit" ? <Spinner /> : <Send />}
              Submit
            </Button>
          </FormSection.Aside>
        </FormSection.Header>
        <div className="min-w-0">
          {error && (
            <Alert variant="destructive" className="mb-4">
              <AlertTitle>The server refused the file</AlertTitle>
              <AlertDescription className="font-mono text-xs whitespace-pre-wrap">{error}</AlertDescription>
            </Alert>
          )}
          {plan && passed && errors > 0 && (
            <p className="mb-4 text-sm text-muted-foreground">
              The server accepted the file, so it can be submitted, although the browser's checks found {errors} {errors === 1 ? "problem" : "problems"}.
            </p>
          )}
          {plan ? (
            <PlanPreview plan={plan} />
          ) : (
            !error && (
              <p className="text-sm text-muted-foreground">
                {errors > 0 ? `Fix the ${errors} ${errors === 1 ? "error" : "errors"} above first; ` : ""}
                Run a dry run to see the jobs, their pools and dependencies, and each HLS ladder as the server plans it from the real input.
              </p>
            )
          )}
        </div>
      </FormSection>
    </>
  );
}
