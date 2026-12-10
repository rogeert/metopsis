import { FormSection } from "@/components/form";
import { Bound } from "../bound";
import { RunSettings } from "./RunSettings";
import { ScheduleSettings } from "./ScheduleSettings";

/** Settings every job of the file gets unless it sets its own. */
export function DefaultsPanel() {
  return (
    <Bound.Scope path={["defaults"]}>
      <FormSection>
        <FormSection.Header title="Running" description="Every job of the file gets these, unless the job sets its own." />
        <FormSection.Content>
          <RunSettings />
        </FormSection.Content>
      </FormSection>
      <FormSection>
        <FormSection.Header title="When the batch runs" description="A start time for every job, and jobs of other batches the whole batch waits for." />
        <FormSection.Content>
          <ScheduleSettings batch />
        </FormSection.Content>
      </FormSection>
      <FormSection>
        <FormSection.Header title="Labels" description="Free key/values on every job: who asked, which library, which title." />
        <FormSection.Content>
          <Bound.Entries name="labels" label="Labels" keyPlaceholder="label" valuePlaceholder="value" />
        </FormSection.Content>
      </FormSection>
    </Bound.Scope>
  );
}
