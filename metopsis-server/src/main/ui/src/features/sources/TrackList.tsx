import { Search } from "lucide-react";
import { type ReactNode, useState } from "react";
import type { StreamView } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { InputGroup, InputGroupAddon, InputGroupInput } from "@/components/ui/input-group";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { cn } from "@/lib/utils";
import { languageName } from "./plan";
import { details, GROUPS, streamName } from "./streams";

/** More rows than this and a list gets a filter and scrolls inside a fixed height. */
export const LONG_LIST = 6;

const ARIA: Record<StreamView["kind"], string> = { VIDEO: "Video", AUDIO: "Audio", SUBTITLE: "Subtitle", OTHER: "Other" };

/** What a filter matches: language (name and code), title, codec, and the flags. */
export function matches(s: StreamView, query: string): boolean {
  const q = query.trim().toLowerCase();
  if (!q) return true;
  return [languageName(s), s.language, s.title, details(s), s.forced ? "forced" : null, s.isDefault ? "default" : null]
    .filter(Boolean)
    .some((t) => (t as string).toLowerCase().includes(q));
}

/**
 * A kind's tracks to tick: a header with how many are picked and All / None, then one compact row
 * per track. A long list (subtitles often number dozens) gets a filter and scrolls in a fixed
 * height, so it never takes the page (custom: shadcn has no track list; built from its tokens).
 */
export function TrackGroup({
  kind,
  streams,
  picked,
  keyOf,
  onChange,
  usable = () => true,
  unusable,
}: {
  kind: "AUDIO" | "SUBTITLE";
  streams: readonly StreamView[];
  picked: readonly number[];
  keyOf(s: StreamView): number;
  onChange(next: number[]): void;
  usable?(s: StreamView): boolean;
  /** Why a track cannot be picked: a short label at its end and a longer title. */
  unusable?: { label: string; title: string };
}) {
  const [query, setQuery] = useState("");
  const long = streams.length > LONG_LIST;
  const shown = long ? streams.filter((s) => matches(s, query)) : streams;
  const pickable = streams.filter(usable);
  const count = pickable.filter((s) => picked.includes(keyOf(s))).length;
  const toggle = (key: number, on: boolean) => onChange(on ? [...picked.filter((k) => k !== key), key] : picked.filter((k) => k !== key));
  const { title } = GROUPS.find((g) => g.kind === kind)!;
  return (
    <Group
      kind={kind}
      count={`${count} of ${pickable.length}`}
      actions={
        <>
          <Button variant="ghost" size="xs" onClick={() => onChange(pickable.map(keyOf))} aria-label={`Every ${title.toLowerCase()} track`}>
            All
          </Button>
          <Button variant="ghost" size="xs" onClick={() => onChange([])} aria-label={`No ${title.toLowerCase()} track`}>
            None
          </Button>
        </>
      }
    >
      <div className="overflow-hidden rounded-lg border">
        {long && (
          <div className="border-b bg-muted/30 p-1.5">
            <InputGroup className="h-8 bg-background">
              <InputGroupAddon>
                <Search />
              </InputGroupAddon>
              <InputGroupInput value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Filter by language, title or codec" aria-label={`Filter the ${title.toLowerCase()}`} />
            </InputGroup>
          </div>
        )}
        <ul className={cn("divide-y", long && "max-h-72 overflow-y-auto overscroll-contain")} aria-label={title}>
          {shown.map((s) => {
            const ok = usable(s);
            const on = ok && picked.includes(keyOf(s));
            return (
              <li key={s.index} title={ok ? undefined : unusable?.title}>
                <TrackRow stream={s} checked={on} disabled={!ok} note={ok ? null : (unusable?.label ?? null)}>
                  <Checkbox checked={on} disabled={!ok} onCheckedChange={(v) => toggle(keyOf(s), v === true)} aria-label={`${ARIA[kind]} stream ${s.index}`} />
                </TrackRow>
              </li>
            );
          })}
          {shown.length === 0 && <li className="px-3 py-4 text-center text-sm text-muted-foreground">No track matches “{query}”</li>}
        </ul>
      </div>
    </Group>
  );
}

/** The video track to package, one of several (or none, when `none` is given). */
export function VideoPick({
  streams,
  value,
  keyOf,
  onChange,
  none,
}: {
  streams: readonly StreamView[];
  value: number | null;
  keyOf(s: StreamView): number;
  onChange(next: number | null): void;
  /** The label of a "no video" choice; without it there is none. */
  none?: string;
}) {
  return (
    <Group kind="VIDEO" count={streams.length === 1 ? null : `${streams.length} tracks`}>
      <RadioGroup
        value={value === null ? "none" : String(value)}
        onValueChange={(v) => onChange(v === "none" ? null : Number(v))}
        aria-label="Video track"
        className="gap-0 divide-y overflow-hidden rounded-lg border"
      >
        {streams.map((s) => (
          <TrackRow key={s.index} stream={s} checked={value === keyOf(s)}>
            <RadioGroupItem value={String(keyOf(s))} aria-label={`Video stream ${s.index}`} />
          </TrackRow>
        ))}
        {none && (
          <Label className={cn(ROW, value === null && "bg-accent/40")}>
            <RadioGroupItem value="none" aria-label={none} />
            <span className="text-sm">{none}</span>
          </Label>
        )}
      </RadioGroup>
    </Group>
  );
}

function Group({ kind, count, actions, children }: { kind: StreamView["kind"]; count: string | null; actions?: ReactNode; children: ReactNode }) {
  const { title, icon: Icon } = GROUPS.find((g) => g.kind === kind)!;
  return (
    <section aria-label={title} className="@container/tracks grid min-w-0 gap-1.5">
      <h3 className="flex h-7 items-center gap-2 text-sm font-medium">
        <Icon className="size-4 text-muted-foreground" />
        {title}
        {count && <span className="num text-xs font-normal text-muted-foreground">{count}</span>}
        {actions && <span className="ml-auto flex gap-0.5">{actions}</span>}
      </h3>
      {children}
    </section>
  );
}

const ROW = "flex min-w-0 cursor-pointer items-center gap-3 px-3 py-2 font-normal transition-colors hover:bg-accent/50";

/** One track on one line: name, title and flags; codec details at the end, when there is room. */
function TrackRow({ stream: s, checked, disabled, note, children }: { stream: StreamView; checked: boolean; disabled?: boolean; note?: string | null; children: ReactNode }) {
  return (
    <Label className={cn(ROW, checked && "bg-accent/40", disabled && "cursor-default opacity-60 hover:bg-transparent")}>
      {children}
      <span className="flex min-w-0 flex-1 items-center gap-1.5">
        <span className="shrink-0 font-medium">{streamName(s)}</span>
        {s.title && <span className="min-w-0 truncate text-sm text-muted-foreground">{s.title}</span>}
        {s.isDefault && <Badge variant="secondary">default</Badge>}
        {s.forced && <Badge variant="secondary">forced</Badge>}
        {s.hdr && <Badge variant="outline">HDR</Badge>}
      </span>
      <span className="shrink-0 text-xs text-muted-foreground @max-lg/tracks:hidden">{note ?? details(s)}</span>
      {note && <span className="shrink-0 text-xs text-muted-foreground @lg/tracks:hidden">{note}</span>}
      <span className="num w-8 shrink-0 text-right font-mono text-xs text-muted-foreground" title="Stream index">
        #{s.index}
      </span>
    </Label>
  );
}
