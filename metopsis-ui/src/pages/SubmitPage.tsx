import { useEffect, useState } from "react";
import { useNavigate } from "react-router";
import { FlaskConical, Send } from "lucide-react";
import { toast } from "sonner";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Label } from "@/components/ui/label";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { Textarea } from "@/components/ui/textarea";
import { YamlEditor } from "@/components/YamlEditor";
import { api, unwrap } from "@/api/client";
import type { ValidationView } from "@/api/types";
import { parseVariables } from "@/lib/variables";
import { jobsStore } from "@/store/jobs";

const DRAFT_KEY = "metopsis-submit-draft";

const EXAMPLE = `apiVersion: metopsis/v1
kind: JobBatch
group: example
vars: { out: out }
jobs:
  - id: clip
    task:
      type: ffmpeg
      args: [-f, lavfi, -i, "testsrc2=size=1280x720:rate=25:duration=10",
             -c:v, libx264, -preset, veryfast, -y, "\${out}/clip.mp4"]
      createDirectories: ["\${out}"]
      mediaDuration: 10s
`;

function readDraft(): string {
  try {
    return window.localStorage.getItem(DRAFT_KEY) ?? EXAMPLE;
  } catch {
    return EXAMPLE;
  }
}

function yamlBody(text: string) {
  return {
    body: text as never,
    bodySerializer: (body: unknown) => body as string,
    headers: { "Content-Type": "application/yaml" },
  };
}

function Preview({ plan }: { plan: ValidationView }) {
  return (
    <div className="flex flex-col gap-3">
      {plan.plans.map((p) => (
        <Card key={p.key}>
          <CardHeader>
            <CardTitle className="text-sm">
              {p.key}: {p.strategy} · {p.codec} on {p.hardware}
            </CardTitle>
            <p className="font-mono text-xs text-muted-foreground">
              {p.source} → {p.output}
            </p>
          </CardHeader>
          <CardContent className="flex flex-col gap-2 text-xs">
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Rendition</TableHead>
                  <TableHead>Size</TableHead>
                  <TableHead>Bitrate</TableHead>
                  <TableHead>Codecs</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {p.video.map((v) => (
                  <TableRow key={v.name}>
                    <TableCell>{v.name}</TableCell>
                    <TableCell className="font-mono">
                      {v.width}×{v.height}
                    </TableCell>
                    <TableCell className="font-mono">
                      {v.bitrateKbps} / {v.maxRateKbps} kb/s
                    </TableCell>
                    <TableCell className="font-mono">{v.codecs}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
            {p.audio.length > 0 && <span>Audio: {p.audio.join(", ")}</span>}
            {p.subtitles.length > 0 && <span>Subtitles: {p.subtitles.join(", ")}</span>}
            {p.warnings.map((w) => (
              <span key={w} className="text-warning">
                {w}
              </span>
            ))}
          </CardContent>
        </Card>
      ))}
      <Card>
        <CardHeader>
          <CardTitle className="text-sm">
            {plan.jobs.length} jobs{plan.group && ` in ${plan.group}`}
          </CardTitle>
        </CardHeader>
        <CardContent>
          <ul className="flex flex-col gap-1 text-xs">
            {plan.jobs.map((j) => (
              <li key={j.key} className="flex flex-wrap items-center gap-2">
                <span className="font-mono">{j.key}</span>
                <Badge variant="outline" className="font-mono">
                  {j.pool}
                </Badge>
                {j.dependsOn.length > 0 && <span className="text-muted-foreground">after {j.dependsOn.join(", ")}</span>}
              </li>
            ))}
          </ul>
          {plan.pools.length > 0 && <p className="mt-2 text-xs text-muted-foreground">Pools used: {plan.pools.join(", ")}</p>}
        </CardContent>
      </Card>
    </div>
  );
}

export function SubmitPage() {
  const navigate = useNavigate();
  const [text, setText] = useState(readDraft);
  const [variables, setVariables] = useState("");
  const [schema, setSchema] = useState<object | null>(null);
  const [plan, setPlan] = useState<ValidationView | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    // the schema guides the editor only; the server validates for real
    void api.GET("/api/schema/job-file", { parseAs: "json" }).then(({ data }) => setSchema((data as unknown as object | undefined) ?? null));
  }, []);

  useEffect(() => {
    try {
      window.localStorage.setItem(DRAFT_KEY, text);
    } catch {
      // private mode: no draft
    }
    setPlan(null);
  }, [text]);

  async function validate() {
    setBusy(true);
    setProblem(null);
    try {
      setPlan(unwrap(await api.POST("/api/jobs:validate", { ...yamlBody(text), params: { query: { var: parseVariables(variables) } } })));
    } catch (error) {
      setProblem(error instanceof Error ? error.message : String(error));
    } finally {
      setBusy(false);
    }
  }

  async function submit() {
    setBusy(true);
    setProblem(null);
    try {
      const result = unwrap(await api.POST("/api/jobs", { ...yamlBody(text), params: { query: { var: parseVariables(variables) } } }));
      jobsStore.getState().merge(result.jobs);
      result.warnings.forEach((w) => toast.warning(w));
      toast.success(`${result.jobs.length} jobs submitted`);
      navigate(result.group ? `/jobs?group=${encodeURIComponent(result.group)}` : "/jobs");
    } catch (error) {
      setProblem(error instanceof Error ? error.message : String(error));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="grid h-full grid-cols-1 gap-4 overflow-auto p-4 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)] lg:overflow-hidden">
      <div className="flex min-h-[28rem] flex-col gap-3">
        <div className="min-h-0 flex-1">
          <YamlEditor value={text} onChange={setText} schema={schema} />
        </div>
        <div className="flex flex-col gap-1.5">
          <Label htmlFor="vars">Variables</Label>
          <Textarea
            id="vars"
            rows={2}
            placeholder={"out=/media/out\n# one name=value per line; overrides vars: in the file"}
            className="font-mono text-xs"
            value={variables}
            onChange={(e) => setVariables(e.target.value)}
          />
        </div>
        <div className="flex gap-2">
          <Button variant="outline" disabled={busy} onClick={() => void validate()}>
            <FlaskConical />
            Dry run
          </Button>
          <Button disabled={busy} onClick={() => void submit()}>
            <Send />
            Submit
          </Button>
        </div>
      </div>
      <div className="flex flex-col gap-3 lg:overflow-auto">
        {problem && (
          <Alert variant="destructive">
            <AlertTitle>Rejected</AlertTitle>
            <AlertDescription className="font-mono text-xs whitespace-pre-wrap">{problem}</AlertDescription>
          </Alert>
        )}
        {plan ? (
          <Preview plan={plan} />
        ) : (
          !problem && (
            <p className="text-sm text-muted-foreground">
              Dry run shows what the file would submit (jobs, dependencies and, for HLS, the probed rendition ladder) without
              running anything.
            </p>
          )
        )}
      </div>
    </div>
  );
}
