import { useId, useState } from "react";
import { DocLabel, FormSection } from "@/components/form";
import { Field, FieldDescription, FieldError } from "@/components/ui/field";
import { Textarea } from "@/components/ui/textarea";
import { EXTRACT_CODECS } from "../model/jobFile";
import { Bound, useBound } from "../bound";
import { StreamSelectField, Unavailable, useInputTracks } from "./InputTracks";

/** A `thumbnails` task: one image every few seconds. */
export function ThumbnailsTaskForm() {
  return (
    <FormSection>
      <FormSection.Header title="Thumbnails" description="One JPEG every few seconds, for seek previews." />
      <FormSection.Content>
        <Bound.Text name="input" label="Input" mono placeholder="${in}/movie.mkv" className="col-span-full" />
        <Bound.Text name="output" label="Output folder" mono placeholder="${out}/thumbnails" className="col-span-full" />
        <Bound.Text name="every" label="Every" mono placeholder="10s" />
        <Bound.Text name="width" label="Width" integer suffix="px" placeholder="320" doc="Height follows the aspect ratio." />
      </FormSection.Content>
    </FormSection>
  );
}

/** An `extract` task: one stream of the input to a file; the output's extension picks the format. */
export function ExtractTaskForm() {
  const { value: codec } = useBound(["codec"]);
  const tracks = useInputTracks();
  const aac = typeof codec === "string" && codec.toLowerCase() === "aac";
  return (
    <FormSection>
      <FormSection.Header
        title="Extract a stream"
        description="One stream of the input written to a file of its own. The output's extension picks the format: .mka or .ac3 for audio, .srt or .vtt for text subtitles, .sup for PGS, .mkv for video."
      />
      <FormSection.Content>
        <Bound.Text name="input" label="Input" mono placeholder="${in}/movie.mkv" className="col-span-full" />
        <Bound.Text name="output" label="Output file" mono placeholder="${out}/movie.it.mka" className="col-span-full" />
        {tracks.source ? (
          <StreamSelectField name="stream" label="Stream" source={tracks.source} kind={null} />
        ) : (
          <>
            <Bound.Text name="stream" label="Stream" integer placeholder="1" doc="Its index in the input, as metopsis probe lists it." />
            <Unavailable probed={tracks} />
          </>
        )}
        <Bound.Choice name="codec" label="Codec" options={EXTRACT_CODECS} defaultValue="copy" />
        {aac && <Bound.Text name="bitrate" label="Bitrate" integer suffix="kb/s" placeholder="192" doc="Unset: 192, or 384 above two channels." />}
      </FormSection.Content>
    </FormSection>
  );
}

/** An `ffmpeg` task: the arguments, one per line (an argument may contain spaces). */
export function FfmpegTaskForm() {
  return (
    <FormSection>
      <FormSection.Header
        title="FFmpeg command"
        description="The arguments after ffmpeg. Metopsis adds progress reporting and log levels; include -y or -n yourself."
      />
      <FormSection.Content className="@xl:grid-cols-1">
        <ArgsField />
        <Bound.Tags name="createDirectories" label="Create folders first" placeholder="${out}" doc="FFmpeg does not create output folders." />
        <Bound.Text name="mediaDuration" label="Media duration" mono placeholder="10s" doc="How long the output is, for the progress bar when FFmpeg cannot tell." />
      </FormSection.Content>
    </FormSection>
  );
}

function ArgsField() {
  const id = useId();
  const { value, set } = useBound("args");
  const args = Array.isArray(value) ? value.map(String) : [];
  const [draft, setDraft] = useState<string | null>(null);
  const missingOverwrite = args.length > 0 && !args.includes("-y") && !args.includes("-n");
  return (
    <Field className="gap-1.5" data-invalid={args.length === 0 || undefined}>
      <DocLabel htmlFor={id} doc="Each line is one argument, passed as is: no shell, no quoting.">
        Arguments
      </DocLabel>
      <Textarea
        id={id}
        rows={Math.min(16, Math.max(6, args.length + 1))}
        spellCheck={false}
        className="font-mono text-xs"
        value={draft ?? args.join("\n")}
        onFocus={() => setDraft(args.join("\n"))}
        onBlur={() => setDraft(null)}
        onChange={(e) => {
          setDraft(e.target.value);
          set(e.target.value.split("\n").filter((line) => line.length > 0));
        }}
      />
      {args.length === 0 ? (
        <FieldError className="text-xs">An ffmpeg task needs its arguments.</FieldError>
      ) : missingOverwrite ? (
        <FieldDescription className="text-xs text-warning">Without -y or -n, Metopsis adds -n: an existing output makes the job fail.</FieldDescription>
      ) : (
        <FieldDescription className="text-xs">{args.length} arguments</FieldDescription>
      )}
    </Field>
  );
}
