import { useState } from "react";
import { Bar, BarChart, CartesianGrid, XAxis, YAxis } from "recharts";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { type ChartConfig, ChartContainer, ChartTooltip, ChartTooltipContent } from "@/components/ui/chart";
import { Skeleton } from "@/components/ui/skeleton";
import { api, unwrap } from "@/api/client";
import type { PoolView } from "@/api/types";
import { Page } from "@/components/page";
import { usePolling } from "@/lib/usePolling";
import { useJobs } from "@/store/jobs";

const POLL_MS = 3000;

const chartConfig = {
  inUse: { label: "In use", color: "var(--chart-2)" },
  free: { label: "Free", color: "var(--muted)" },
} satisfies ChartConfig;

export function PoolsPage() {
  const [pools, setPools] = useState<PoolView[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const jobs = useJobs((s) => s.jobs);

  // pools have no stream: poll while the page is visible
  usePolling(async () => {
    try {
      setPools(unwrap(await api.GET("/api/pools")));
      setError(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    }
  }, POLL_MS);

  const queued = new Map<string, number>();
  for (const job of Object.values(jobs)) {
    if (job.status === "QUEUED") queued.set(job.pool, (queued.get(job.pool) ?? 0) + 1);
  }
  const data = (pools ?? []).map((p) => ({ name: p.name, inUse: p.inUse, free: Math.max(0, p.capacity - p.inUse) }));

  return (
    <Page>
      <Page.Header crumbs={[{ label: "Pools" }]} />
      <Page.Body width="max-w-5xl">
        <Page.Intro title="Pools" description="Permits in use out of each pool's capacity on this server, and the jobs waiting for one." />
        {error && (
          <Alert variant="destructive">
            <AlertTitle>Could not read the pools</AlertTitle>
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        )}
        <Card>
          <CardHeader>
            <CardTitle>In use</CardTitle>
            <CardDescription>Refreshed every few seconds while this page is open.</CardDescription>
          </CardHeader>
          <CardContent>
            {pools === null ? (
              <Skeleton className="h-64 w-full" />
            ) : (
              <ChartContainer config={chartConfig} className="h-64 w-full">
                <BarChart data={data} layout="vertical" margin={{ left: 16 }}>
                  <CartesianGrid horizontal={false} />
                  <XAxis type="number" allowDecimals={false} />
                  <YAxis type="category" dataKey="name" width={80} tickLine={false} axisLine={false} />
                  <ChartTooltip content={<ChartTooltipContent />} />
                  <Bar dataKey="inUse" stackId="a" fill="var(--color-inUse)" radius={[4, 0, 0, 4]} isAnimationActive={false} />
                  <Bar dataKey="free" stackId="a" fill="var(--color-free)" radius={[0, 4, 4, 0]} isAnimationActive={false} />
                </BarChart>
              </ChartContainer>
            )}
          </CardContent>
        </Card>
        <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
          {(pools ?? []).map((p) => (
            <Card key={p.name}>
              <CardHeader>
                <CardDescription className="font-mono">{p.name}</CardDescription>
                <CardTitle className="text-2xl tabular-nums">
                  {p.inUse}
                  <span className="text-base font-normal text-muted-foreground"> / {p.capacity}</span>
                </CardTitle>
              </CardHeader>
              <CardContent className="text-xs text-muted-foreground">{queued.get(p.name) ?? 0} queued</CardContent>
            </Card>
          ))}
        </div>
      </Page.Body>
    </Page>
  );
}
