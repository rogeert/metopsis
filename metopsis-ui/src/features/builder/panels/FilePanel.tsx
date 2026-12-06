import { TriangleAlert } from "lucide-react";
import { FormSection } from "@/components/form";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Bound } from "../bound";
import { isObject } from "../model/jobFile";
import { setIn } from "../model/yamlDoc";
import { useBuilder } from "../store";
import { useValue } from "../useJobFile";

/** The batch: what the file is, its group, its variables. */
export function FilePanel() {
  const value = useValue();
  const header = isObject(value) && value.apiVersion === "metopsis/v1" && value.kind === "JobBatch";
  return (
    <>
      {!header && (
        <Alert>
          <TriangleAlert />
          <AlertDescription className="flex flex-wrap items-center gap-3">
            <span>
              A job file starts with <code className="font-mono">apiVersion: metopsis/v1</code> and <code className="font-mono">kind: JobBatch</code>.
            </span>
            <Button
              size="sm"
              variant="outline"
              onClick={() =>
                useBuilder.getState().edit((doc) => {
                  setIn(doc, ["apiVersion"], "metopsis/v1");
                  setIn(doc, ["kind"], "JobBatch");
                })
              }
            >
              Add them
            </Button>
          </AlertDescription>
        </Alert>
      )}
      <FormSection>
        <FormSection.Header title="Group" description="Names the jobs of this file together: list, follow and cancel them as one." />
        <FormSection.Content>
          <Bound.Text
            name="group"
            label="Group"
            placeholder="manchester-by-the-sea"
            mono
            hint="A title id is a good group: one per movie or episode."
          />
        </FormSection.Content>
      </FormSection>
      <FormSection>
        <FormSection.Header
          title="Variables"
          description={
            <>
              Paths and values the jobs use as <code className="font-mono">{"${name}"}</code>. <code className="font-mono">{"${env:NAME}"}</code> reads
              the server's environment instead.
            </>
          }
        />
        <FormSection.Content>
          <Bound.Entries name="vars" label="Variables" keyPlaceholder="name" valuePlaceholder="/media/in" hint="Review & submit can override them for one submission." />
        </FormSection.Content>
      </FormSection>
    </>
  );
}
