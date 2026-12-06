import { Info } from "lucide-react";
import { useId, useState } from "react";
import { DocLabel, Disclosure, FormSection, OptionCards, Segmented } from "@/components/form";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { Field, FieldDescription } from "@/components/ui/field";
import { Input } from "@/components/ui/input";
import { ToggleGroup, ToggleGroupItem } from "@/components/ui/toggle-group";
import { Bound, useBound } from "../bound";
import { CODECS, HARDWARE, isObject, LADDER_PRESETS, LANGUAGES, RUNGS, SEGMENT_FORMATS, SPEEDS, STRATEGIES } from "../model/jobFile";

/** An `hls` task: source and output, the ladder, codec and hardware, packaging, audio, subtitles. */
export function HlsTaskForm({ pool }: { pool: unknown }) {
  return (
    <>
      <FormSection>
        <FormSection.Header title="Source and output" description="The video to stream and the folder the HLS goes to." />
        <FormSection.Content className="@xl:grid-cols-1">
          <Bound.Text name="input" label="Input" mono placeholder="${in}/movie.mkv" doc="A file the server can read: a path, or a URL FFmpeg can open." />
          <Bound.Text
            name="output"
            label="Output folder"
            mono
            placeholder="${out}/movie"
            hint="master.m3u8, then video/720p/, audio/it/, sub/it/: each with playlist.m3u8, init.mp4 and segments."
          />
        </FormSection.Content>
      </FormSection>
      <FormSection>
        <FormSection.Header title="Video" description="The renditions a player switches between, and how they are encoded." />
        <FormSection.Content>
          <LadderField />
          <Bound.Choice name="codec" label="Codec" options={CODECS} cards columns={3} defaultValue="h264" />
          <HardwareField pool={pool} />
        </FormSection.Content>
      </FormSection>
      <FormSection>
        <FormSection.Header title="Audio" description="Each kept track becomes a language in the player, AAC stereo by default." />
        <FormSection.Content>
          <Bound.Scope path={["audio"]}>
            <Bound.Tags
              name="languages"
              label="Languages"
              placeholder="All tracks"
              suggestions={LANGUAGES}
              className="col-span-full"
              doc="ISO 639 codes (ita, eng): the tracks to keep, in the source's order; the source's default track stays the default. Empty: every track."
            />
            <Bound.Text name="bitrate" label="Bitrate" integer suffix="kb/s" placeholder="128" />
            <Bound.Text name="channels" label="Channels" integer placeholder="2" doc="2 = stereo downmix, plays everywhere. 6 keeps 5.1." />
          </Bound.Scope>
        </FormSection.Content>
      </FormSection>
      <FormSection>
        <FormSection.Header title="Subtitles and packaging" />
        <FormSection.Content>
          <Bound.Toggle
            name="subtitles"
            label="Subtitles"
            defaultValue
            className="col-span-full"
            hint="Text subtitles (SRT, ASS) become WebVTT tracks; bitmap ones (PGS) are skipped with a warning."
          />
          <Disclosure title="Packaging" summary="segments, strategy">
            <Bound.Text name="segmentDuration" label="Segment duration" mono placeholder="6s" doc="Key frames are forced on every boundary so renditions switch cleanly." />
            <Bound.Choice name="segmentFormat" label="Segments" options={SEGMENT_FORMATS} defaultValue="fmp4" />
            <Bound.Choice name="strategy" label="Strategy" options={STRATEGIES} cards defaultValue="single-pass" />
          </Disclosure>
        </FormSection.Content>
      </FormSection>
    </>
  );
}

const CUSTOM = "custom";

/** The keys each hardware type takes besides `type`, as the server's parser allows them. */
const OPTION_KEYS: Record<string, readonly string[]> = {
  cpu: ["speed"],
  nvenc: ["speed", "device", "zeroCopy"],
  vaapi: ["speed", "device"],
  qsv: ["speed"],
  videotoolbox: ["speed"],
};

/** A preset name, or a list of rungs: picked as toggles. Rungs written as objects stay in the YAML. */
function LadderField() {
  const { value, set } = useBound("ladder");
  const list = Array.isArray(value) ? value : null;
  const mode = list ? CUSTOM : typeof value === "string" ? value : "standard";
  const named = (list ?? []).filter((r): r is string => typeof r === "string");
  const objects = (list ?? []).filter(isObject);
  return (
    <Field className="col-span-full gap-2">
      <DocLabel doc="Renditions bigger than the source are dropped: a 720p source never gets a 1080p rendition.">Ladder</DocLabel>
      <Segmented
        label="Ladder"
        value={mode}
        options={[...LADDER_PRESETS, { value: CUSTOM, label: "Choose", description: "Pick the rungs" }]}
        onChange={(v) => set(v === CUSTOM ? ["1080p", "720p"] : v === "standard" ? undefined : v, { flow: true })}
      />
      {list ? (
        <ToggleGroup
          type="multiple"
          variant="outline"
          size="sm"
          aria-label="Rungs"
          className="flex-wrap"
          value={named}
          onValueChange={(v) => {
            const rungs = RUNGS.filter((r) => v.includes(r));
            set([...rungs, ...objects], { flow: objects.length === 0 });
          }}
        >
          {RUNGS.map((r) => (
            <ToggleGroupItem key={r} value={r} className="px-3 font-mono text-xs data-[state=on]:bg-primary data-[state=on]:text-primary-foreground">
              {r}
            </ToggleGroupItem>
          ))}
        </ToggleGroup>
      ) : (
        <FieldDescription className="text-xs">{LADDER_PRESETS.find((p) => p.value === mode)?.description}</FieldDescription>
      )}
      {objects.length > 0 && (
        <FieldDescription className="text-xs">
          Plus {objects.length} custom {objects.length === 1 ? "rung" : "rungs"} ({objects.map((o) => String(o.name)).join(", ")}): edit them in the YAML.
        </FieldDescription>
      )}
    </Field>
  );
}

/**
 * `hardware: nvenc`, or `hardware: { type: nvenc, speed: quality, device: 1 }` when options are
 * set. The form writes the short form until an option needs the long one.
 */
function HardwareField({ pool }: { pool: unknown }) {
  const { value, set } = useBound("hardware");
  const raw = (isObject(value) ? String(value.type ?? "cpu") : typeof value === "string" ? value : "cpu").trim().toLowerCase();
  const type = raw === "cuda" ? "nvenc" : raw;
  const options = isObject(value) ? value : {};
  // the server refuses keys a type does not have (device on cpu): only the shared ones carry over
  const choose = (t: string) => {
    const kept = Object.fromEntries(Object.entries(options).filter(([k]) => k !== "type" && (OPTION_KEYS[t] ?? []).includes(k)));
    set(Object.keys(kept).length ? { type: t, ...kept } : t === "cpu" ? undefined : t);
  };
  const setOption = (key: string, v: unknown) => {
    const next: Record<string, unknown> = { type, ...options, [key]: v };
    if (v === undefined) delete next[key];
    const extra = Object.keys(next).filter((k) => k !== "type");
    set(extra.length ? next : type === "cpu" ? undefined : type);
  };
  return (
    <>
      <Field className="col-span-full gap-2">
        <DocLabel>Hardware</DocLabel>
        <OptionCards label="Hardware" value={type} options={HARDWARE} onChange={choose} columns={3} />
      </Field>
      {type !== "cpu" && (
        <Alert className="col-span-full">
          <Info />
          <AlertDescription>
            <p>
              The video encode runs in the server's <code className="font-mono">{typeof pool === "string" && pool ? pool : type}</code> pool
              {typeof pool === "string" && pool ? " (set above)" : ", named after the hardware"}: the server must configure it (
              <code className="font-mono">metopsis.engine.pools.{typeof pool === "string" && pool ? pool : type}</code>), or it rejects the job. Its
              size is how many encodes share the GPU at once.
            </p>
          </AlertDescription>
        </Alert>
      )}
      <Disclosure title="Encoder options" summary={Object.keys(options).filter((k) => k !== "type").join(", ") || "defaults"}>
        <Field className="gap-1.5">
          <DocLabel>Speed</DocLabel>
          <Segmented label="Speed" value={typeof options.speed === "string" ? options.speed : "balanced"} options={SPEEDS} onChange={(v) => setOption("speed", v === "balanced" ? undefined : v)} />
        </Field>
        {type === "nvenc" && (
          <Field className="gap-1.5">
            <DocLabel doc="Keep decoded frames on the GPU (decode, scale and encode there). Off: decode on the CPU, for sources the GPU cannot decode.">
              Zero copy
            </DocLabel>
            <Segmented
              label="Zero copy"
              value={options.zeroCopy === false ? "off" : "on"}
              options={[
                { value: "on", label: "On" },
                { value: "off", label: "Off" },
              ]}
              onChange={(v) => setOption("zeroCopy", v === "off" ? false : undefined)}
            />
          </Field>
        )}
        {(type === "nvenc" || type === "vaapi") && (
          <DeviceField type={type} value={options.device} onChange={(v) => setOption("device", v)} />
        )}
      </Disclosure>
    </>
  );
}

/** The NVENC GPU index (a whole number) or the VA-API render node (a path). */
function DeviceField({ type, value, onChange }: { type: string; value: unknown; onChange(v: unknown): void }) {
  const id = useId();
  const shown = value === undefined || value === null ? "" : String(value);
  const [draft, setDraft] = useState<string | null>(null);
  const commit = (text: string) => {
    const t = text.trim();
    if (t === "") onChange(undefined);
    else if (type !== "nvenc") onChange(t);
    else if (/^\d+$/.test(t)) onChange(Number(t));
  };
  return (
    <Field className="gap-1.5">
      <DocLabel htmlFor={id} doc={type === "nvenc" ? "The GPU's index, 0 for the first." : "The render node, e.g. /dev/dri/renderD128."}>
        Device
      </DocLabel>
      <Input
        id={id}
        className="font-mono text-xs"
        value={draft ?? shown}
        inputMode={type === "nvenc" ? "numeric" : undefined}
        spellCheck={false}
        placeholder={type === "nvenc" ? "0" : "/dev/dri/renderD128"}
        onFocus={() => setDraft(shown)}
        onChange={(e) => setDraft(e.target.value)}
        onBlur={(e) => {
          commit(e.target.value);
          setDraft(null);
        }}
        onKeyDown={(e) => e.key === "Enter" && e.currentTarget.blur()}
      />
    </Field>
  );
}
