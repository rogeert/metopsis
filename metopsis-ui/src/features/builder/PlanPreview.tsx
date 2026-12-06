import { AudioLines, Captions, FileVideo, Folder, ListTree } from "lucide-react";
import type { PlanView, ValidationView } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { PlanGraph } from "./PlanGraph";

/** The server's dry run: the jobs it would create and, for each HLS job, the probed plan. */
export function PlanPreview({ plan }: { plan: ValidationView }) {
  return (
    <div className="grid gap-4">
      <Card>
        <CardHeader>
          <CardTitle className="text-sm">
            {plan.jobs.length} {plan.jobs.length === 1 ? "job" : "jobs"}
            {plan.group && <span className="font-normal text-muted-foreground"> in {plan.group}</span>}
          </CardTitle>
          {plan.pools.length > 0 && <CardDescription>Pools: {plan.pools.join(", ")}</CardDescription>}
        </CardHeader>
        <CardContent>
          <PlanGraph plan={plan} />
        </CardContent>
      </Card>
      {plan.plans.map((p) => (
        <HlsPlanCard key={p.key} plan={p} />
      ))}
    </div>
  );
}

const PLAN_ICONS: Record<string, typeof FileVideo> = { hls: FileVideo, "hls-audio": AudioLines, "hls-subtitles": Captions };

function HlsPlanCard({ plan }: { plan: PlanView }) {
  const merge = plan.master === "merge";
  const Icon = plan.video.length === 0 && plan.type === "hls" ? AudioLines : (PLAN_ICONS[plan.type] ?? FileVideo);
  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex flex-wrap items-center gap-2 text-sm">
          <Icon className="size-4" />
          {plan.key}
          {plan.codec && <Badge variant="secondary">{plan.codec}</Badge>}
          {plan.hardware && <Badge variant="secondary">{plan.hardware}</Badge>}
          {plan.video.length > 0 && <Badge variant="outline">{plan.strategy}</Badge>}
          {plan.type === "hls" && plan.video.length === 0 && <Badge variant="outline">audio only</Badge>}
          {merge && <Badge variant="outline">adds to the package</Badge>}
        </CardTitle>
        <CardDescription className="font-mono text-xs break-all">{plan.source}</CardDescription>
      </CardHeader>
      <CardContent className="grid gap-4">
        {plan.video.length > 0 && (
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Rendition</TableHead>
              <TableHead>Size</TableHead>
              <TableHead className="text-right">Bitrate</TableHead>
              <TableHead>Codecs</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {plan.video.map((v) => (
              <TableRow key={v.name}>
                <TableCell className="font-medium">{v.name}</TableCell>
                <TableCell className="num font-mono text-xs">
                  {v.width}×{v.height}
                </TableCell>
                <TableCell className="num text-right font-mono text-xs">
                  {v.bitrateKbps} / {v.maxRateKbps} kb/s
                </TableCell>
                <TableCell className="font-mono text-xs">{v.codecs}</TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
        )}
        <OutputTree plan={plan} />
        {plan.warnings.map((w) => (
          <p key={w} className="text-xs text-warning">
            {w}
          </p>
        ))}
      </CardContent>
    </Card>
  );
}

/** The folders the job will write: rendition names are folder names. A track job adds to a master it does not own. */
function OutputTree({ plan }: { plan: PlanView }) {
  const merge = plan.master === "merge";
  const groups: [string, string[]][] = [
    ["video", plan.video.map((v) => v.name)],
    ["audio", plan.audio],
    ["sub", plan.subtitles],
  ];
  return (
    <div className="rounded-md border bg-muted/30 p-3 font-mono text-xs">
      <div className="mb-1 flex items-center gap-1.5 text-muted-foreground">
        <ListTree className="size-3.5" />
        <span className="break-all">{plan.output}</span>
      </div>
      <ul className="grid gap-0.5 pl-5">
        <li>
          master.m3u8
          {merge && <span className="text-muted-foreground"> (updated: the new tracks are added to it)</span>}
        </li>
        {groups
          .filter(([, names]) => names.length > 0)
          .map(([dir, names]) => (
            <li key={dir}>
              <span className="flex items-center gap-1">
                <Folder className="size-3 text-muted-foreground" />
                {dir}/
              </span>
              <ul className="pl-5">
                {names.map((n) => (
                  <li key={n} className="text-muted-foreground">
                    <span className="text-foreground">{n}/</span> playlist.m3u8 …
                  </li>
                ))}
              </ul>
            </li>
          ))}
      </ul>
    </div>
  );
}
