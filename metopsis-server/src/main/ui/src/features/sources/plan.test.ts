import { describe, expect, it } from "vitest";
import type { SourceView, StreamView } from "@/api/types";
import { check } from "@/features/builder/model/problems";
import { defaultSelection, type Destination, fileOptions, jobFileOf, type PackageChoice, planJobs, type Selection, streamLabel, titleLabel, titleLabels } from "./plan";

function stream(s: Partial<StreamView> & Pick<StreamView, "index" | "kind" | "position" | "codec">): StreamView {
  return {
    codecLongName: null,
    language: null,
    title: null,
    isDefault: false,
    forced: false,
    channels: null,
    channelLayout: null,
    sampleRate: null,
    width: null,
    height: null,
    frameRate: null,
    hdr: false,
    textBased: false,
    bitRate: null,
    extension: "mka",
    folder: null,
    packageable: true,
    ...s,
  };
}

/** Video, Italian E-AC-3 (default), English DTS, Italian commentary AAC, SubRip en, forced SubRip it, PGS en. */
const SOURCE: SourceView = {
  root: "inbox",
  path: "Severance.S01E03.mkv",
  file: "/media/inbox/Severance.S01E03.mkv",
  container: "Matroska / WebM",
  durationMillis: 3_000_000,
  sizeBytes: 1,
  bitRate: null,
  title: { kind: "EPISODE", title: null, year: null, show: "Severance", season: 1, episode: 3 },
  streams: [
    stream({ index: 0, kind: "VIDEO", position: 1, codec: "hevc", width: 1920, height: 1080, extension: "mkv" }),
    stream({ index: 1, kind: "AUDIO", position: 1, codec: "eac3", language: "ita", folder: "it", isDefault: true, extension: "eac3" }),
    stream({ index: 2, kind: "AUDIO", position: 2, codec: "dts", language: "eng", folder: "en", extension: "dts" }),
    stream({ index: 3, kind: "AUDIO", position: 3, codec: "aac", language: "ita", folder: "it", extension: "m4a" }),
    stream({ index: 4, kind: "SUBTITLE", position: 1, codec: "subrip", language: "eng", folder: "en", textBased: true, extension: "srt" }),
    stream({ index: 5, kind: "SUBTITLE", position: 2, codec: "subrip", language: "ita", folder: "it", textBased: true, forced: true, extension: "srt" }),
    stream({ index: 6, kind: "SUBTITLE", position: 3, codec: "hdmv_pgs_subtitle", language: "eng", folder: "en", extension: "sup", packageable: false }),
  ],
};

const NEW: Destination = {
  folder: "/lib/shows/Severance/s01/e03",
  packageFolder: "/lib/shows/Severance/s01/e03/hls",
  fileName: "Severance - S01E03",
  packageExists: false,
  tracks: [],
  files: [],
};

/** Packaging on, with these picks (stream indexes). */
const pkg = (p: Partial<PackageChoice>, files: Selection["files"] = {}): Selection => ({
  package: { enabled: true, mode: "one", video: null, audio: [], subtitles: [], ...p },
  files,
});
const tracks = (p: Partial<PackageChoice>) => pkg({ ...p, mode: "tracks" });
/** Files only, packaging off. */
const files = (f: Selection["files"]): Selection => ({ ...defaultSelection(SOURCE), files: f });

describe("planning jobs from a source", () => {
  it("picks every packageable track for the package, off until it is turned on", () => {
    expect(defaultSelection(SOURCE)).toEqual({
      package: { enabled: false, mode: "one", video: 0, audio: [1, 2, 3], subtitles: [4, 5] },
      files: {},
    });
    expect(planJobs(SOURCE, NEW, defaultSelection(SOURCE)).jobs).toEqual([]);
  });

  it("makes the package one job taking exactly the picked tracks", () => {
    const plan = planJobs(SOURCE, NEW, pkg({ video: 0, audio: [3, 1], subtitles: [5] }));
    expect(plan.problems).toEqual([]);
    expect(plan.jobs.map((j) => j.id)).toEqual(["package"]);
    // one video in the source: the default one, not named
    expect(plan.jobs[0].task).toEqual({
      type: "hls",
      input: SOURCE.file,
      output: NEW.packageFolder,
      audio: { tracks: [1, 3] },
      subtitles: { tracks: [2] },
    });
    expect(plan.jobs[0].label).toBe("Package the video, 2 audio tracks and 1 subtitle track (one job)");

    const twoVideos = { ...SOURCE, streams: [...SOURCE.streams, { ...SOURCE.streams[0], index: 7, position: 2 }] };
    expect(planJobs(twoVideos, NEW, pkg({ video: 7, audio: [2] })).jobs[0].task).toMatchObject({ video: { track: 2 }, audio: { tracks: [2] }, subtitles: false });

    const audioOnly = planJobs(SOURCE, NEW, pkg({ audio: [2] }));
    expect(audioOnly.jobs[0].task).toMatchObject({ video: false, audio: { tracks: [2] }, subtitles: false });
  });

  it("makes the package a job per track when asked, named apart", () => {
    const plan = planJobs(SOURCE, NEW, tracks({ video: 0, audio: [1, 3], subtitles: [4, 5] }));
    expect(plan.problems).toEqual([]);
    expect(plan.jobs.map((j) => [j.id, j.dependsOn ?? []])).toEqual([
      ["package", []],
      ["audio-it", ["package"]],
      ["audio-it-2", ["package"]],
      ["sub-en", ["package"]],
      ["sub-it-forced", ["package"]],
    ]);
    expect(plan.jobs[0].task).toEqual({ type: "hls", input: SOURCE.file, output: NEW.packageFolder, audio: false, subtitles: false });
    expect(plan.jobs[1].task).toEqual({ type: "hls-audio", input: SOURCE.file, output: NEW.packageFolder, track: 1, name: "it", default: true });
    expect(plan.jobs[2].task).toMatchObject({ track: 3, name: "it-2" });
    expect(plan.jobs[2].task).not.toHaveProperty("default");
    expect(plan.jobs[4].task).toEqual({ type: "hls-subtitles", input: SOURCE.file, output: NEW.packageFolder, track: 2, name: "it-forced", forced: true });
  });

  it("adds picked tracks to an existing package one job each, beside the tracks it has", () => {
    const existing = { ...NEW, packageExists: true, tracks: ["audio/it", "audio/EN", "sub/en"] };
    for (const mode of ["one", "tracks"] as const) {
      const plan = planJobs(SOURCE, existing, pkg({ mode, audio: [2], subtitles: [4] }));
      expect(plan.problems).toEqual([]);
      expect(plan.jobs.map((j) => j.id)).toEqual(["audio-en-2", "sub-en-2"]);
      expect(plan.jobs[0].dependsOn).toBeUndefined();
      expect(plan.jobs[0].task).not.toHaveProperty("default");
    }
    expect(planJobs(SOURCE, existing, pkg({ audio: [2] })).warnings[0]).toContain("added to it, one job each");
  });

  it("makes an audio-only package per track from the first picked track, by position", () => {
    const plan = planJobs(SOURCE, NEW, tracks({ audio: [1, 3], subtitles: [4] }));
    expect(plan.jobs[0].task).toEqual({ type: "hls", input: SOURCE.file, output: NEW.packageFolder, video: false, audio: { tracks: [1] }, subtitles: false });
    // two Italian tracks are fine: picked by position, not by language
    expect(plan.jobs.map((j) => j.id)).toEqual(["package", "audio-it-2", "sub-en"]);
  });

  it("needs something to package, and something for subtitles to join", () => {
    expect(planJobs(SOURCE, NEW, pkg({})).problems[0]).toBe("Pick at least one track to package, or turn packaging off.");
    expect(planJobs(SOURCE, NEW, pkg({ subtitles: [4] })).problems[0]).toContain("so the subtitles have one to join");
    expect(planJobs(SOURCE, { ...NEW, packageExists: true }, pkg({ subtitles: [4] })).problems).toEqual([]);
  });

  it("warns that packaging the video again rewrites an existing master", () => {
    const existing = { ...NEW, packageExists: true, tracks: ["audio/it"] };
    expect(planJobs(SOURCE, existing, pkg({ video: 0, audio: [1] })).warnings[0]).toContain("rewrites its master.m3u8");
    const plan = planJobs(SOURCE, existing, tracks({ video: 0, audio: [1] }));
    expect(plan.warnings[0]).toContain("rewrites its master.m3u8");
    // the server refuses a folder the package has on disk unless replaced: the master is rewritten anyway
    expect(plan.jobs[1].task).toMatchObject({ name: "it", replace: true });
  });

  it("makes the first picked track the default of a new package when the source's default is not picked", () => {
    const plan = planJobs(SOURCE, NEW, tracks({ video: 0, audio: [2, 3] }));
    expect(plan.jobs.filter((j) => j.task.default).map((j) => j.id)).toEqual(["audio-en"]);
  });

  it("names extracted files apart from those already in the title's folder", () => {
    const plan = planJobs(SOURCE, { ...NEW, files: ["Severance - S01E03.EN.srt"] }, files({ 4: "srt" }));
    expect(plan.jobs[0].output).toBe("/lib/shows/Severance/s01/e03/Severance - S01E03.en.2.srt");
  });

  it("extracts files next to the package, named after the title and language", () => {
    const plan = planJobs(SOURCE, NEW, pkg({ subtitles: [4], audio: [1] }, { 0: "mp4", 2: "aac", 4: "srt", 5: "vtt", 6: "sup" }));
    const extracted = plan.jobs.filter((j) => j.kind === "file");
    expect(extracted.map((j) => j.output)).toEqual([
      "/lib/shows/Severance/s01/e03/Severance - S01E03.mp4",
      "/lib/shows/Severance/s01/e03/Severance - S01E03.en.m4a",
      "/lib/shows/Severance/s01/e03/Severance - S01E03.en.srt",
      "/lib/shows/Severance/s01/e03/Severance - S01E03.it.forced.vtt",
      "/lib/shows/Severance/s01/e03/Severance - S01E03.en.sup",
    ]);
    const clash = planJobs(SOURCE, NEW, files({ 4: "mks", 6: "mks" }));
    expect(clash.jobs.map((j) => j.output.split("/").at(-1))).toEqual(["Severance - S01E03.en.mks", "Severance - S01E03.en.2.mks"]);
    expect(extracted[1].task).toEqual({ type: "extract", input: SOURCE.file, output: extracted[1].output, stream: 2, codec: "aac" });
    expect(extracted[0].task).not.toHaveProperty("codec");
  });

  it("offers the files each stream can become", () => {
    const ids = (i: number) => fileOptions(SOURCE.streams[i]).map((o) => o.id);
    expect(ids(0)).toEqual(["mkv", "mp4"]);
    expect(ids(1)).toEqual(["original", "mka", "aac"]);
    expect(ids(3)).toEqual(["original", "mka"]);
    expect(ids(4)).toEqual(["srt", "vtt", "mks"]);
    expect(ids(6)).toEqual(["sup", "mks"]);
    expect(streamLabel(SOURCE.streams[5])).toBe("Italian forced subtitles");
    expect(streamLabel({ ...SOURCE.streams[3], title: "Commento del regista" })).toBe("Italian audio (Commento del regista)");
    expect(streamLabel({ ...SOURCE.streams[2], title: "english" })).toBe("English audio");
  });

  it("writes a job file the builder's checks accept, labelled with the title", () => {
    const plan = planJobs(SOURCE, NEW, tracks({ video: 0, audio: [1] }));
    const one = jobFileOf(planJobs(SOURCE, NEW, pkg({ video: 0, audio: [1, 3], subtitles: [4] }, { 4: "srt" })), { group: "g", labels: {} });
    expect(one).toContain("      audio:\n        tracks:\n          - 1\n          - 3\n");
    expect(check(one).problems.filter((p) => p.severity === "error")).toEqual([]);
    const text = jobFileOf(plan, { group: titleLabel(SOURCE.title, "x"), labels: titleLabels(SOURCE.title) });
    expect(text).toContain("group: Severance S01E03\n");
    expect(text).toContain("defaults:\n  labels:\n    media: episode\n    show: Severance\n    season: \"1\"\n    episode: \"3\"\n");
    expect(text).toContain("  - id: audio-it\n    dependsOn:\n      - package\n    task:\n      type: hls-audio\n");
    expect(check(text).problems.filter((p) => p.severity === "error")).toEqual([]);
  });

  it("keeps a ${ in a path literal: the job file would read it as a variable", () => {
    const odd = { ...SOURCE, file: "/media/${weird}.mkv" };
    const text = jobFileOf(planJobs(odd, NEW, files({ 4: "srt" })), { group: "g", labels: {} });
    expect(text).toContain("input: /media/$${weird}.mkv\n");
  });

  it("labels movies with their year", () => {
    const movie = { kind: "MOVIE" as const, title: "Arrival", year: 2016, show: null, season: null, episode: null };
    expect(titleLabel(movie, "x")).toBe("Arrival (2016)");
    expect(titleLabels(movie)).toEqual({ media: "movie", title: "Arrival", year: "2016" });
  });
});
