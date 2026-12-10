import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { ValidationView } from "@/api/types";
import { minimalChange } from "@/lib/minimalChange";
import { TooltipProvider } from "@/components/ui/tooltip";
import { addDependency, addJob, removeDependency, setTaskType } from "./actions";
import { Bound } from "./bound";
import { kindOf, newJob, packagesOf } from "./model/jobFile";
import { check } from "./model/problems";
import { HlsTaskForm } from "./panels/HlsTaskForm";
import { TrackTaskForm } from "./panels/TrackTaskForm";
import { pipelineOf } from "./PipelineGraph";
import { planGraphOf } from "./PlanGraph";
import { builderHistory, replaceText, useBuilder } from "./store";

const HEADER = "apiVersion: metopsis/v1\nkind: JobBatch\n";

const FILE = `${HEADER}jobs:
  - id: stream
    task:
      type: hls
      input: in.mkv
      output: /hls/movie
`;

const messages = (text: string) => check(text).problems.map((p) => `${p.severity}: ${p.message} @ ${p.path.join(".")}`);

beforeEach(() => {
  vi.useFakeTimers();
  replaceText(FILE);
  vi.advanceTimersByTime(1000);
  builderHistory.getState().clear();
});

afterEach(() => {
  vi.useRealTimers();
});

describe("new jobs of each kind", () => {
  it("points a track job at the last package of the file and makes it wait for it", () => {
    const job = newJob("hls-audio", ["stream"], [{ id: "stream", output: "/hls/movie" }]);
    expect(job).toEqual({ id: "dub", dependsOn: ["stream"], task: { type: "hls-audio", input: "${in}/dub.m4a", output: "/hls/movie" } });
    expect(newJob("hls-subtitles", []).dependsOn).toBeUndefined();
  });

  it("makes an audio-only package an hls task without video", () => {
    const job = newJob("hls-audio-only", []);
    expect(job.task).toMatchObject({ type: "hls", video: false, subtitles: false });
    expect(kindOf(job)).toBe("hls-audio-only");
    expect(check(`${HEADER}jobs:\n  - id: audio\n    task: { type: hls, input: a.flac, output: out, video: false }\n`).problems).toEqual([]);
  });

  it("adds a dub to the file's package from the menu", () => {
    addJob("hls-audio");
    const { text, job } = useBuilder.getState();
    expect(text).toContain("  - id: dub\n    dependsOn:\n      - stream\n    task:\n      type: hls-audio\n");
    expect(text).toContain("      output: /hls/movie\n");
    expect(job).toBe(1);
    expect(check(text).problems.filter((p) => p.severity === "error")).toEqual([]);
  });

  it("lists the packages of the file", () => {
    expect(packagesOf(check(FILE).value)).toEqual([{ id: "stream", output: "/hls/movie", index: 0 }]);
  });
});

describe("checks mirror the server parser", () => {
  it("needs video or audio in a package, and refuses video keys without video", () => {
    const found = messages(`${HEADER}jobs:
  - id: s
    task: { type: hls, input: a, output: b, video: false, audio: false, ladder: standard, codec: hevc, segmentFormat: ts }
`);
    expect(found).toContain(
      "error: A package needs video or audio. To add subtitles to an existing package, use an Add subtitles job @ jobs.0.task.video",
    );
    expect(found).toContain("error: ladder has no effect without video: remove it @ jobs.0.task.ladder");
    expect(found).toContain("error: codec has no effect without video: remove it @ jobs.0.task.codec");
    // HEVC in TS is only a problem with video
    expect(found.some((m) => m.includes("MPEG-TS"))).toBe(false);
  });

  it("checks how tracks are picked and named", () => {
    const found = messages(`${HEADER}jobs:
  - id: dub
    task:
      type: hls-audio
      input: a.m4a
      output: /hls/movie
      track: 1
      languages: [ita]
      language: italian
      name: it dub
      title: 'The "dub"'
      forced: true
`);
    expect(found).toContain("error: Choose tracks by position (track) or by language (languages), not both @ jobs.0.task.languages");
    expect(found).toContain('error: language: "italian" is not an ISO 639 code (ita, it, eng) @ jobs.0.task.language');
    expect(found).toContain('error: name: "it dub" is a folder name: letters, digits, - and _ only @ jobs.0.task.name');
    expect(found).toContain('error: title cannot contain " (it is quoted in the playlist) @ jobs.0.task.title');
    expect(found).toContain("error: forced: not a key of a hls-audio task @ jobs.0.task.forced");
  });

  it("accepts encryption on an hls task, as the server does", () => {
    const found = messages(`${FILE.trimEnd()}\n      encryption: aes-128\n`);
    expect(found.filter((m) => m.includes("encryption"))).toEqual([]);
  });

  it("refuses two jobs adding the same named track to one package, or a job not waiting for its package", () => {
    const found = messages(`${HEADER}jobs:
  - id: stream
    task: { type: hls, input: in.mkv, output: /hls/movie }
  - id: dub
    dependsOn: [stream]
    task: { type: hls-audio, input: a.m4a, output: /hls/movie, name: it-dub }
  - id: dub2
    task: { type: hls-audio, input: b.m4a, output: /hls/movie/, name: it-dub }
  - id: subs
    task: { type: hls-subtitles, input: it.srt, output: /hls/movie, name: it-dub }
`);
    expect(found).toContain("error: audio/it-dub is also added by job 'dub': give one of them another name @ jobs.2.task.name");
    expect(found).toContain("error: 'stream' writes the package this job adds to: add it to Runs after, so the tracks are added once it is written @ jobs.2.dependsOn");
    // subtitles go to sub/, not audio/: no clash
    expect(found.filter((m) => m.includes("jobs.3.task.name"))).toEqual([]);
    expect(found.filter((m) => m.includes("jobs.1."))).toEqual([]);
  });

  it("takes the picked tracks of a package, by track or by language but not both", () => {
    const picked = `${HEADER}jobs:
  - id: s
    task: { type: hls, input: a, output: b, video: { track: 2 }, audio: { tracks: [1, 3] }, subtitles: { tracks: [2] } }
`;
    expect(messages(picked)).toEqual([]);
    expect(messages(picked.replace("tracks: [1, 3] }", "tracks: [1, 3], languages: [ita] }"))).toContain(
      "error: Choose audio by track or by language, not both @ jobs.0.task.audio.tracks",
    );
  });

  it("compares track folders ignoring case, and reads null as absent, like the server", () => {
    const found = messages(`${HEADER}jobs:
  - id: stream
    task: { type: hls, input: in.mkv, output: /hls/movie }
  - id: dub
    dependsOn: [stream]
    task: { type: hls-audio, input: a.m4a, output: /hls/movie, name: it-dub }
  - id: dub2
    dependsOn: [stream]
    task: { type: hls-audio, input: b.m4a, output: /hls/movie, name: IT-Dub }
  - id: radio
    task: { type: hls, input: a.flac, output: /hls/radio, video: false, ladder: null, codec: ~ }
`);
    expect(found).toContain("error: audio/IT-Dub is also added by job 'dub': give one of them another name @ jobs.2.task.name");
    expect(found.filter((m) => m.includes("jobs.3."))).toEqual([]);
  });
});

describe("actions", () => {
  it("connecting jobs adds a dependency and refuses a cycle", () => {
    addJob("thumbnails");
    expect(addDependency("stream", "thumbs")).toBe(true);
    expect(useBuilder.getState().text).toContain("    dependsOn: [stream]\n");
    expect(addDependency("thumbs", "stream")).toBe(false);
    expect(removeDependency("stream", "thumbs")).toBe(true);
    expect(useBuilder.getState().text).not.toContain("dependsOn");
  });

  it("turning a job into a track job keeps its input and points it at a package", () => {
    addJob("thumbnails");
    setTaskType(1, "hls-subtitles");
    const { text } = useBuilder.getState();
    expect(text).toContain("  - id: thumbs\n    task:\n      type: hls-subtitles\n      input: ${in}/movie.mkv\n      output: /hls/movie\n    dependsOn: [stream]\n");
  });

  it("turning a job its package waits for into a track job adds no cycle", () => {
    replaceText(`${HEADER}jobs:
  - id: stream
    dependsOn: [prep]
    task: { type: hls, input: in.mkv, output: /hls/movie }
  - id: prep
    task: { type: thumbnails, input: in.mkv, output: /thumbs }
`);
    setTaskType(1, "hls-audio");
    const { text } = useBuilder.getState();
    expect(text).toContain("  - id: prep\n    task:\n      type: hls-audio\n");
    expect(text).not.toContain("  - id: prep\n    dependsOn");
    expect(text).not.toMatch(/- id: prep[\s\S]*dependsOn/);
    // the builder says why the dub cannot run, instead of a cycle the server refuses less clearly
    expect(messages(text)).toContain(
      "error: 'stream' writes the package this job adds to: add it to Runs after, so the tracks are added once it is written @ jobs.1.dependsOn",
    );
  });
});

describe("forms", () => {
  it("switching video off writes video: false and drops the video keys", () => {
    replaceText(`${HEADER}jobs:\n  - id: s\n    task:\n      type: hls\n      input: a\n      output: b\n      ladder: [720p]\n      codec: hevc\n      strategy: per-rendition\n`);
    render(
      <TooltipProvider>
        <Bound.Scope path={["jobs", 0, "task"]}>
          <HlsTaskForm pool={undefined} step="source" />
          <HlsTaskForm pool={undefined} step="encoding" />
        </Bound.Scope>
      </TooltipProvider>,
    );
    expect(screen.getByText("Ladder")).toBeTruthy();
    act(() => {
      fireEvent.click(screen.getByRole("switch", { name: "Video" }));
    });
    const { text } = useBuilder.getState();
    expect(text).toContain("      video: false\n");
    expect(text).not.toContain("ladder");
    expect(text).not.toContain("codec");
    // the server accepts a strategy without video: the user's choice stays for when video is back
    expect(text).toContain("      strategy: per-rendition\n");
    expect(screen.queryByText("Ladder")).toBeNull();
  });

  it("offers the file's packages and picks tracks by position", () => {
    replaceText(`${FILE}  - id: subs\n    task: { type: hls-subtitles, input: it.srt, output: elsewhere }\n`);
    render(
      <TooltipProvider>
        <Bound.Scope path={["jobs", 1, "task"]}>
          <TrackTaskForm type="hls-subtitles" index={1} />
        </Bound.Scope>
      </TooltipProvider>,
    );
    act(() => {
      fireEvent.click(screen.getByRole("button", { name: /stream/ }));
    });
    let text = useBuilder.getState().text;
    expect(text).toContain("output: /hls/movie");
    expect(text).toContain("dependsOn: [stream]");
    act(() => {
      fireEvent.click(screen.getByRole("radio", { name: "By position" }));
    });
    text = useBuilder.getState().text;
    expect(text).toContain("track: 1");
  });
});

describe("graphs", () => {
  it("draws the pipeline with dependencies and a dashed link for a job that does not wait for its package", () => {
    const value = check(`${HEADER}jobs:
  - id: stream
    task: { type: hls, input: in.mkv, output: /hls/movie }
  - id: subs
    task: { type: hls-subtitles, input: it.srt, output: /hls/movie }
  - id: thumbs
    dependsOn: [stream]
    task: { type: thumbnails, input: in.mkv, output: t }
`).value;
    const jobs = (value as { jobs: Record<string, unknown>[] }).jobs;
    const { nodes, edges } = pipelineOf(jobs, 1, new Map([[1, 2]]), new Map());
    expect(nodes.map((n) => [n.id, n.data.kind, n.data.selected, n.data.errors])).toEqual([
      ["stream", "hls", false, 0],
      ["subs", "hls-subtitles", true, 2],
      ["thumbs", "thumbnails", false, 0],
    ]);
    expect(edges.map((e) => `${e.id}:${e.data?.removable}`)).toEqual(["stream->thumbs:true", "stream~>subs:false"]);
  });

  it("draws the dry run's jobs with their HLS steps", () => {
    const validation = {
      group: null,
      pools: ["cpu"],
      jobs: [
        { key: "dub/audio-it-dub", name: "dub · audio-it-dub", pool: "cpu", dependsOn: [] },
        { key: "dub/master", name: "dub · master", pool: "cpu", dependsOn: ["dub/audio-it-dub"] },
      ],
      plans: [
        {
          key: "dub",
          type: "hls-audio",
          source: "a.m4a",
          output: "/hls/movie",
          master: "merge",
          hardware: null,
          codec: null,
          strategy: "single-pass",
          video: [],
          audio: ["it-dub"],
          subtitles: [],
          steps: [
            { id: "audio-it-dub", kind: "audio", description: "Encode audio it-dub", dependsOn: [] },
            { id: "master", kind: "master", description: "Add to master.m3u8", dependsOn: ["audio-it-dub"] },
          ],
          warnings: [],
        },
      ],
    } satisfies ValidationView;
    const { nodes, edges } = planGraphOf(validation);
    expect(nodes.map((n) => [n.data.step, n.data.job, n.data.kind, n.data.merge])).toEqual([
      ["audio-it-dub", "dub", "audio", false],
      ["master", "dub", "master", true],
    ]);
    expect(edges.map((e) => e.id)).toEqual(["dub/audio-it-dub->dub/master"]);
  });
});

describe("yaml editor", () => {
  it("applies a form edit as the smallest change, so folds and the cursor stay", () => {
    expect(minimalChange("a: 1\nb: 2\nc: 3\n", "a: 1\nb: 20\nc: 3\n")).toEqual({ from: 9, to: 9, insert: "0" });
    expect(minimalChange("same", "same")).toBeNull();
    expect(minimalChange("abc", "")).toEqual({ from: 0, to: 3, insert: "" });
  });
});
