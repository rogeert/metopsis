import { AudioLines, Captions, Film, Info, type LucideIcon } from "lucide-react";
import { useId, useState } from "react";
import { DocLabel, Disclosure, FormSection, OptionCards, Segmented } from "@/components/form";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Field, FieldDescription, FieldError } from "@/components/ui/field";
import { Switch } from "@/components/ui/switch";
import { cn } from "@/lib/utils";
import { Input } from "@/components/ui/input";
import { ToggleGroup, ToggleGroupItem } from "@/components/ui/toggle-group";
import { Bound, useBound, useError } from "../bound";
import { HlsTracksField, useInputTracks } from "./InputTracks";
import { deleteIn, setIn } from "../model/yamlDoc";
import { useBuilder } from "../store";
import { CODECS, ENCRYPTIONS, HARDWARE, isObject, LADDER_PRESETS, RUNGS, SEGMENT_FORMATS, SPEEDS, STRATEGIES } from "../model/jobFile";

/**
 * An `hls` task, one step of the job editor at a time: what it packages and from where (`source`),
 * the ladder, codec, hardware and audio (`encoding`), segments and encryption (`packaging`).
 */
export function HlsTaskForm({ pool, step }: { pool: unknown; step: "source" | "encoding" | "packaging" }) {
  const { path, value } = useBound([]);
  const task = (value ?? {}) as Record<string, unknown>;
  const video = task.video !== false;
  const audio = task.audio !== false;
  // the input's tracks, read from the file: then tracks are picked from it, never by language codes
  const known = useInputTracks().source !== null;
  const filter = isObject(task.audio) && Array.isArray(task.audio.languages) && task.audio.languages.length > 0;
  if (step === "source") {
    return (
    <>
      <ContentField />
      <HlsTracksField />
      <FormSection>
        <FormSection.Header title="Source and output" description={video ? "The video to stream and the folder the HLS goes to." : "The audio to stream and the folder the HLS goes to."} />
        <FormSection.Content className="@xl:grid-cols-1">
          <Bound.Text
            name="input"
            label="Input"
            mono
            placeholder={video ? "${in}/movie.mkv" : "${in}/episode.flac"}
            doc="A file the server can read: a path, or a URL FFmpeg can open."
          />
          <Bound.Text
            name="output"
            label="Output folder"
            mono
            placeholder="${out}/movie"
            hint={
              video
                ? "master.m3u8, then video/720p/, audio/it/, sub/it/: each with playlist.m3u8, init.mp4 and segments."
                : "master.m3u8, then audio/it/ (one folder per language): each with playlist.m3u8, init.mp4 and segments."
            }
          />
        </FormSection.Content>
      </FormSection>
    </>
    );
  }
  if (step === "packaging") {
    return (
      <FormSection>
        <FormSection.Header title="Packaging" description="Segments, encryption, and how the encodes are split into processes." />
        <FormSection.Content>
          <Bound.Text name="segmentDuration" label="Segment duration" mono placeholder="6s" doc="Key frames are forced on every boundary so renditions switch cleanly." />
          <Bound.Choice name="segmentFormat" label="Segments" options={SEGMENT_FORMATS} defaultValue="fmp4" />
          <Bound.Choice
            name="encryption"
            label="Encryption"
            options={ENCRYPTIONS}
            defaultValue="none"
            cards
            columns={2}
            hint="AES-128 needs the server's key store (metopsis.server.playback.key-store); the keys never leave it."
          />
          {video && <Bound.Choice name="strategy" label="Strategy" options={STRATEGIES} cards defaultValue="single-pass" className="col-span-full" />}
        </FormSection.Content>
      </FormSection>
    );
  }
  return (
    <>
      {!video && !audio && (
        <Alert>
          <AlertDescription>This package has neither video nor audio: turn one on in the Source step.</AlertDescription>
        </Alert>
      )}
      {video && (
        <FormSection>
          <FormSection.Header title="Video" description="The renditions a player switches between, and how they are encoded." />
          <FormSection.Content>
            <LadderField />
            <Bound.Choice name="codec" label="Codec" options={CODECS} cards columns={3} defaultValue="h264" />
            <HardwareField pool={pool} />
          </FormSection.Content>
        </FormSection>
      )}
      {audio && (
      <FormSection>
        <FormSection.Header
          title="Audio encoding"
          description={
            known
              ? "How the audio tracks ticked above are encoded: AAC, stereo by default."
              : "How the input's audio tracks are encoded: AAC, stereo by default."
          }
        />
        <FormSection.Content>
          <Bound.Scope path={["audio"]}>
            {known ? (
              filter && (
                <Alert className="col-span-full">
                  <AlertDescription className="flex flex-wrap items-center justify-between gap-2">
                    This job also filters audio by language codes ({String((task.audio as { languages: unknown[] }).languages.join(", "))}). Pick tracks above instead.
                    <Button variant="outline" size="sm" onClick={() => useBuilder.getState().edit((doc) => deleteIn(doc, [...path, "audio", "languages"]))}>
                      Remove the filter
                    </Button>
                  </AlertDescription>
                </Alert>
              )
            ) : (
              // without the file, the only way to choose: a filter the server applies to the tracks it finds when the job runs
              <Bound.Tags
                name="languages"
                label="Keep languages"
                placeholder="Every track"
                className="col-span-full"
                doc="The input cannot be read here (not a file in the server's source folders), so its tracks are not listed. ISO 639 codes (ita, eng) keep only the tracks tagged with them when the job runs. Empty: every track."
              />
            )}
            <Bound.Text name="bitrate" label="Bitrate" integer suffix="kb/s" placeholder="128" />
            <Bound.Text name="channels" label="Channels" integer placeholder="2" doc="2 = stereo downmix, plays everywhere. 6 keeps 5.1." />
          </Bound.Scope>
        </FormSection.Content>
      </FormSection>
      )}
    </>
  );
}

interface ContentCard {
  key: "video" | "audio" | "subtitles";
  label: string;
  hint: string;
  icon: LucideIcon;
}

const CONTENTS: readonly ContentCard[] = [
  { key: "video", label: "Video", hint: "An adaptive ladder of renditions", icon: Film },
  { key: "audio", label: "Audio", hint: "Every language you keep, AAC", icon: AudioLines },
  { key: "subtitles", label: "Subtitles", hint: "Text subtitles as WebVTT", icon: Captions },
];

/**
 * What the package holds. Video and audio are on unless `false`; a package needs one of them. Video
 * off drops the video keys (the server refuses them there); audio off writes `audio: false`, so
 * its settings go too (undo brings them back).
 */
/** "video 2 · audio 1, 3 · subtitles 2": the tracks the task names (the Sources page writes them), or null. */
function picks(task: Record<string, unknown>): string | null {
  const list = (v: unknown) => (Array.isArray(v) ? v.join(", ") : null);
  const parts = [
    isObject(task.video) && task.video.track != null ? `video ${String(task.video.track)}` : null,
    isObject(task.audio) && list(task.audio.tracks) ? `audio ${list(task.audio.tracks)}` : null,
    isObject(task.subtitles) && list(task.subtitles.tracks) ? `subtitles ${list(task.subtitles.tracks)}` : null,
  ].filter(Boolean);
  return parts.length ? parts.join(" · ") : null;
}

function ContentField() {
  const { path, value } = useBound([]);
  const task = (value ?? {}) as Record<string, unknown>;
  const error = useError([...path, "video"]);
  // with the input read, the track lists below show the picks: no need to spell them out
  const listed = useInputTracks().source !== null;
  const on = { video: task.video !== false, audio: task.audio !== false, subtitles: task.subtitles !== false };
  const toggle = (key: ContentCard["key"], next: boolean) =>
    useBuilder.getState().edit((doc) => {
      if (next) deleteIn(doc, [...path, key]);
      else setIn(doc, [...path, key], false);
      if (key === "video" && !next) for (const k of ["ladder", "codec", "hardware"]) deleteIn(doc, [...path, k]);
    });
  return (
    <FormSection>
      <FormSection.Header
        title="What to package"
        description="Video, audio, subtitles, or audio alone (a podcast, a soundtrack). To add a dub or subtitles to an existing package, use an Add audio or Add subtitles job."
      />
      <FormSection.Content>
        <div className="col-span-full grid gap-2 @md:grid-cols-3" role="group" aria-label="What to package">
          {CONTENTS.map((c) => (
            <label
              key={c.key}
              className={cn(
                "flex cursor-pointer items-start gap-3 rounded-lg border p-3 transition-colors hover:bg-accent/50",
                on[c.key] && "border-primary bg-accent/40",
              )}
            >
              <c.icon className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
              <span className="grid flex-1 gap-0.5">
                <span className="text-sm font-medium">{c.label}</span>
                <span className="text-xs text-muted-foreground">{c.hint}</span>
              </span>
              <Switch checked={on[c.key]} onCheckedChange={(v) => toggle(c.key, v)} aria-label={c.label} />
            </label>
          ))}
        </div>
        {error && <FieldError className="col-span-full text-xs">{error}</FieldError>}
        {!listed && picks(task) && <FieldDescription className="col-span-full text-xs">Tracks picked: {picks(task)} (1 is the first of its kind in the input).</FieldDescription>}
        {!on.video && on.audio && (
          <FieldDescription className="col-span-full text-xs">
            Audio only: one stream in the master, on the default language, with every kept language as a choice. Plays in browsers and on phones like any HLS.
          </FieldDescription>
        )}
      </FormSection.Content>
    </FormSection>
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
