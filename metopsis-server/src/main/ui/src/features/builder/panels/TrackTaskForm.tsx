import { FolderInput, Info, Link2 } from "lucide-react";
import { useState } from "react";
import { DocLabel, Disclosure, FormSection, Segmented } from "@/components/form";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Field, FieldDescription } from "@/components/ui/field";
import { addDependency } from "../actions";
import { Bound, useBound } from "../bound";
import { ancestorsOf, folderKey, jobsOf, LANGUAGES, packagesOf, SEGMENT_FORMATS, TRACK_SELECTIONS } from "../model/jobFile";
import { StreamSelectField, Unavailable, useInputTracks } from "./InputTracks";
import { deleteIn, setIn } from "../model/yamlDoc";
import { useBuilder } from "../store";
import { useValue } from "../useJobFile";

type TrackType = "hls-audio" | "hls-subtitles";

const COPY: Record<TrackType, { what: string; input: string; inputHint: string; folder: string }> = {
  "hls-audio": {
    what: "audio track",
    input: "${in}/movie.it-dub.m4a",
    inputHint: "A file with the audio: a dub (.m4a, .mka, .ac3, .wav), or a video whose audio tracks to take.",
    folder: "audio",
  },
  "hls-subtitles": {
    what: "subtitles",
    input: "${in}/movie.it.srt",
    inputHint: "An .srt, .ass or .vtt file, or a video whose text subtitles to take (bitmap ones, PGS, are skipped).",
    folder: "sub",
  },
};

/**
 * An `hls-audio` or `hls-subtitles` task: tracks of a file added to a package another job (or an
 * earlier run) wrote. The package's master.m3u8 is updated in place, so the player offers the new
 * track beside the others.
 */
export function TrackTaskForm({ type, index }: { type: TrackType; index: number }) {
  const copy = COPY[type];
  return (
    <>
      <FormSection>
        <FormSection.Header title="Source and package" description={`The file the ${copy.what} comes from, and the HLS package it joins.`} />
        <FormSection.Content className="@xl:grid-cols-1">
          <Bound.Text name="input" label="Input" mono placeholder={copy.input} hint={copy.inputHint} />
          <PackageField index={index} />
        </FormSection.Content>
      </FormSection>
      <FormSection>
        <FormSection.Header title="Which tracks" description="Which tracks of the input are added." />
        <FormSection.Content>
          <SelectionField type={type} />
        </FormSection.Content>
      </FormSection>
      <FormSection>
        <FormSection.Header title="In the player" description="How the track is named, and whether it plays without being picked." />
        <FormSection.Content>
          <Bound.Text
            name="language"
            label="Language"
            mono
            placeholder="From the input"
            doc="ISO 639 code (ita, it, eng). Sets the track's language when the input has none or a wrong one; it also names the folder."
          />
          <Bound.Text
            name="name"
            label="Folder"
            mono
            placeholder="From the language"
            doc={`The track's folder, ${copy.folder}/<name>/. Set it to add a second track of a language the package has (it-dub beside it).`}
          />
          <Bound.Text name="title" label="Title" placeholder="Italiano (doppiaggio)" className="col-span-full" doc="What the player's menu shows. Default: the language's name." />
          <Bound.Toggle
            name="default"
            label="Default track"
            hint={type === "hls-audio" ? "Plays when the viewer picks nothing; the package's current default is switched off." : "Shown without being picked. Usually off: subtitles are turned on by the viewer."}
          />
          {type === "hls-subtitles" && <Bound.Toggle name="forced" label="Forced" hint="Only the lines a viewer needs (foreign dialogue, signs): players show it with the audio of its language." />}
          <Bound.Toggle
            name="replace"
            label="Replace a track"
            className="col-span-full"
            hint="When the package already has this folder: re-encode it instead of refusing. Without it, the dry run refuses a folder that is taken, so nothing is overwritten by mistake."
          />
        </FormSection.Content>
      </FormSection>
      {type === "hls-audio" && (
        <FormSection>
          <FormSection.Header title="Encoding" description="AAC, like the package's other audio." />
          <FormSection.Content>
            <Bound.Text name="bitrate" label="Bitrate" integer suffix="kb/s" placeholder="128" />
            <Bound.Text name="channels" label="Channels" integer placeholder="2" doc="2 = stereo downmix, plays everywhere. 6 keeps 5.1." />
            <Disclosure title="Segments" summary="match the package">
              <Bound.Text name="segmentDuration" label="Segment duration" mono placeholder="6s" doc="Use the package's segment duration, so the player switches audio cleanly." />
              <Bound.Choice name="segmentFormat" label="Segments" options={SEGMENT_FORMATS} defaultValue="fmp4" />
              <Bound.Text name="sampleRate" label="Sample rate" integer suffix="Hz" placeholder="48000" />
            </Disclosure>
          </FormSection.Content>
        </FormSection>
      )}
    </>
  );
}

/**
 * The package folder, with the packages the file writes offered as one click: choosing one also
 * makes this job wait for the job that writes it.
 */
function PackageField({ index }: { index: number }) {
  const value = useValue();
  const job = jobsOf(value)[index] ?? {};
  const self = typeof job.id === "string" ? job.id : "";
  const { value: output, set } = useBound("output");
  const packages = packagesOf(value).filter((p) => p.index !== index);
  const current = folderKey(output);
  const chosen = packages.find((p) => folderKey(p.output) === current);
  const waits = chosen ? ancestorsOf(jobsOf(value), index).has(chosen.id) : true;
  return (
    <div className="grid gap-2">
      <Bound.Text
        name="output"
        label="Package folder"
        mono
        placeholder="${out}/movie"
        hint="The folder with the package's master.m3u8. The track is written beside the others and the master is updated in place."
      />
      {packages.length > 0 && (
        <div className="flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground">
          <span>Packages in this file</span>
          {packages.map((p) => (
            <Button
              key={p.id}
              type="button"
              variant={folderKey(p.output) === current ? "secondary" : "outline"}
              size="xs"
              className="font-normal"
              onClick={() => {
                set(p.output);
                if (self) addDependency(p.id, self);
              }}
            >
              <FolderInput />
              <span className="font-mono">{p.id}</span>
            </Button>
          ))}
        </div>
      )}
      {chosen && !waits && (
        <Alert variant="destructive">
          <Link2 />
          <AlertTitle>{chosen.id} writes this package</AlertTitle>
          <AlertDescription className="flex flex-wrap items-center gap-2">
            This job must run after it, or there is no master.m3u8 to update yet.
            <Button type="button" size="xs" variant="outline" onClick={() => self && addDependency(chosen.id, self)} disabled={!self}>
              Run after {chosen.id}
            </Button>
          </AlertDescription>
        </Alert>
      )}
      {!chosen && current && (
        <p className="flex items-start gap-1.5 text-xs text-muted-foreground">
          <Info className="mt-0.5 size-3.5 shrink-0" />
          No job of this file writes it: the package must already be there when the job runs (the dry run checks it).
        </p>
      )}
    </div>
  );
}

type Selection = "all" | "languages" | "track";

/** All tracks, the tracks of some languages, or one track by its position: `languages` and `track` exclude each other. */
function SelectionField({ type }: { type: TrackType }) {
  const { path, value: task } = useBound([]);
  const tracks = useInputTracks();
  const t = (task ?? {}) as Record<string, unknown>;
  const fromFile: Selection = t.track !== undefined && t.track !== null ? "track" : Array.isArray(t.languages) && t.languages.length ? "languages" : "all";
  // "By language" with no language yet is a choice the file cannot hold: keep it here until one is typed
  const [picked, setPicked] = useState<Selection | null>(null);
  const mode = fromFile !== "all" ? fromFile : (picked ?? "all");
  const choose = (next: Selection) => {
    setPicked(next);
    useBuilder.getState().edit((doc) => {
      if (next !== "track") deleteIn(doc, [...path, "track"]);
      if (next !== "languages") deleteIn(doc, [...path, "languages"]);
      if (next === "track" && fromFile !== "track") setIn(doc, [...path, "track"], 1);
    });
  };
  return (
    <>
      <Field className="col-span-full gap-2">
        <DocLabel doc={type === "hls-audio" ? "Of the input's audio tracks." : "Of the input's subtitle tracks; an .srt file has one."}>Tracks</DocLabel>
        {/* the input's tracks known: pick from them, not by language codes */}
        <Segmented
          label="Tracks"
          value={mode}
          options={tracks.source && mode !== "languages" ? TRACK_SELECTIONS.filter((s) => s.value !== "languages") : TRACK_SELECTIONS}
          onChange={(v) => choose(v as Selection)}
        />
        <FieldDescription className="text-xs">{TRACK_SELECTIONS.find((s) => s.value === mode)?.description}</FieldDescription>
      </Field>
      {mode === "languages" && (
        <Bound.Tags name="languages" label="Languages" placeholder="ita, eng" suggestions={LANGUAGES} className="col-span-full" doc="ISO 639 codes: the tracks in these languages, in the input's order." />
      )}
      {mode === "track" &&
        (tracks.source ? (
          <StreamSelectField name="track" label="Track" source={tracks.source} kind={type === "hls-audio" ? "AUDIO" : "SUBTITLE"} />
        ) : (
          <>
            <Bound.Text name="track" label="Track" integer placeholder="1" doc="1 is the first track of its kind in the input, 2 the second, ..." />
            <Unavailable probed={tracks} />
          </>
        ))}
    </>
  );
}
