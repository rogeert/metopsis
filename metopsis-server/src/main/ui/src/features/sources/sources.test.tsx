import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { SourceView, StreamView } from "@/api/types";
import { TooltipProvider } from "@/components/ui/tooltip";
import { Bound } from "@/features/builder/bound";
import { addJobs } from "@/features/builder/panels/SourcePanel";
import { HlsTracksField, resolveInput } from "@/features/builder/panels/InputTracks";
import { HlsTaskForm } from "@/features/builder/panels/HlsTaskForm";
import { replaceText, useBuilder } from "@/features/builder/store";
import { type Destination, join, planJobs } from "./plan";

const base = {
  codecLongName: null, title: null, isDefault: false, forced: false, channels: 2, channelLayout: "stereo", sampleRate: 48000, width: null,
  height: null, frameRate: null, hdr: false, textBased: false, bitRate: null, packageable: true, folder: null, language: null,
} satisfies Partial<StreamView>;

/** Video, Italian AC-3, English AAC, English SubRip, English PGS. */
const SOURCE: SourceView = {
  root: "inbox",
  path: "Movies/Arrival (2016)/arrival.mkv",
  file: "/media/inbox/Movies/Arrival (2016)/arrival.mkv",
  container: "Matroska",
  durationMillis: 1000,
  sizeBytes: 1,
  bitRate: null,
  title: { kind: "MOVIE", title: "Arrival", year: 2016, show: null, season: null, episode: null },
  streams: [
    { ...base, index: 0, kind: "VIDEO", position: 1, codec: "h264", width: 1920, height: 800, extension: "mkv" },
    { ...base, index: 1, kind: "AUDIO", position: 1, codec: "ac3", language: "ita", folder: "it", extension: "ac3", isDefault: true },
    { ...base, index: 2, kind: "AUDIO", position: 2, codec: "aac", language: "eng", folder: "en", extension: "m4a" },
    { ...base, index: 3, kind: "SUBTITLE", position: 1, codec: "subrip", language: "eng", folder: "en", extension: "srt", textBased: true },
    { ...base, index: 4, kind: "SUBTITLE", position: 2, codec: "hdmv_pgs_subtitle", language: "eng", folder: "en", extension: "sup", packageable: false },
  ],
};

vi.mock("@/features/sources/probe", async (original) => ({
  ...(await original<typeof import("./probe")>()),
  // the server's answer for the input, without a server
  useSourceProbe: (file: string | null) => ({ source: file === SOURCE.file ? SOURCE : null, error: null, loading: false }),
}));

const HEADER = "apiVersion: metopsis/v1\nkind: JobBatch\n";
const DEST: Destination = { folder: "/lib/movies/Arrival (2016)", packageFolder: "/lib/movies/Arrival (2016)/hls", fileName: "Arrival (2016)", packageExists: false, tracks: [], files: [] };

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

describe("a job's input", () => {
  it("is the file named with the file's variables and the submit-time ones filled in", () => {
    expect(resolveInput("${in}/arrival.mkv", { in: "/media/inbox" }, [])).toBe("/media/inbox/arrival.mkv");
    expect(resolveInput("${in}/arrival.mkv", { in: "/old" }, [{ name: "in", value: "D:\\media" }])).toBe("D:\\media/arrival.mkv");
    expect(resolveInput("movies/arrival.mkv", {}, []), "relative: resolved by the server against the jobs folder").toBeNull();
    expect(resolveInput("${env:HOME}/a.mkv", {}, [])).toBeNull();
    expect(resolveInput("https://x/a.m3u8", {}, [])).toBeNull();
  });
});

describe("the tracks of an hls job's input", () => {
  function show(task: string) {
    replaceText(`${HEADER}jobs:\n  - id: movie\n    task:\n      type: hls\n      input: ${SOURCE.file}\n      output: /out\n${task}`);
    vi.advanceTimersByTime(1000);
    render(
      <TooltipProvider>
        <Bound.Scope path={["jobs", 0, "task"]}>
          <HlsTracksField />
        </Bound.Scope>
      </TooltipProvider>,
    );
  }

  it("ticks every track by default and writes the picks when one is left out", () => {
    show("");
    expect(screen.getByRole("checkbox", { name: "Audio stream 1" }).getAttribute("data-state")).toBe("checked");
    act(() => {
      fireEvent.click(screen.getByRole("checkbox", { name: "Audio stream 2" }));
    });
    expect(useBuilder.getState().text).toContain("      audio:\n        tracks: [1]\n");
    act(() => {
      fireEvent.click(screen.getByRole("checkbox", { name: "Subtitle stream 3" }));
    });
    expect(useBuilder.getState().text).toContain("      subtitles: false\n");
    expect(screen.getByRole("checkbox", { name: "Subtitle stream 4" })).toHaveProperty("disabled", true);
  });

  it("goes back to the default when every track is ticked again", () => {
    show("      audio: { tracks: [1], bitrate: 160 }\n");
    act(() => {
      fireEvent.click(screen.getByRole("checkbox", { name: "Audio stream 2" }));
    });
    const text = useBuilder.getState().text;
    expect(text).not.toContain("tracks");
    expect(text).toContain("bitrate: 160");
  });
});

describe("the audio of an hls job whose input is read", () => {
  it("is picked from the file's tracks, not by language codes", () => {
    replaceText(`${HEADER}jobs:
  - id: movie
    task:
      type: hls
      input: ${SOURCE.file}
      output: /out
      audio: { languages: [ita] }
`);
    vi.advanceTimersByTime(1000);
    render(
      <TooltipProvider>
        <Bound.Scope path={["jobs", 0, "task"]}>
          <HlsTaskForm pool={undefined} step="encoding" />
        </Bound.Scope>
      </TooltipProvider>,
    );
    expect(screen.queryByText("Keep languages")).toBeNull();
    act(() => {
      fireEvent.click(screen.getByRole("button", { name: "Remove the filter" }));
    });
    expect(useBuilder.getState().text).not.toContain("languages");
  });
});

describe("adding jobs from a source", () => {
  it("makes an empty file the title's batch", () => {
    replaceText("");
    const plan = planJobs(SOURCE, DEST, { package: { enabled: true, mode: "one", video: 0, audio: [1, 2], subtitles: [3] }, files: {} });
    addJobs(plan, SOURCE, () => {});
    const text = useBuilder.getState().text;
    expect(text).toMatch(/^apiVersion: metopsis\/v1\nkind: JobBatch\ngroup: Arrival \(2016\) /);
    expect(text).toContain("    title: Arrival\n");
    expect(text).toContain("  - id: package\n");
  });

  it("appends to a file with jobs, renaming ids that are taken and the dependencies on them", () => {
    replaceText(`${HEADER}jobs:\n  - id: package\n    task: { type: thumbnails, input: /a.mkv, output: /t }\n`);
    const plan = planJobs(SOURCE, DEST, { package: { enabled: true, mode: "tracks", video: 0, audio: [2], subtitles: [] }, files: {} });
    addJobs(plan, SOURCE, () => {});
    const text = useBuilder.getState().text;
    expect(text).toContain("  - id: package-2\n");
    expect(text).toMatch(/- id: audio-en\n {4}dependsOn:\n {6}- package-2\n/);
    expect(useBuilder.getState().job).toBe(1);
  });

  it("joins paths with the server's separator", () => {
    expect(join("C:\\lib\\movie\\hls", "audio/it")).toBe("C:\\lib\\movie\\hls\\audio\\it");
    expect(join("/lib/movie/hls", "audio/it")).toBe("/lib/movie/hls/audio/it");
  });
});
