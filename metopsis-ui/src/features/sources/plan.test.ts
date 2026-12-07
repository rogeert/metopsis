import { describe, expect, it } from "vitest";
import type { SourceView, StreamView } from "@/api/types";
import { check } from "@/features/builder/model/problems";
import { type Destination, fileOptions, jobFileOf, planJobs, streamLabel, titleLabel, titleLabels } from "./plan";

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

const hls = { hls: true, file: null };

describe("planning jobs from a source", () => {
  it("packages the video and adds each chosen track as its own job, named apart", () => {
    const plan = planJobs(SOURCE, NEW, { 0: hls, 1: hls, 3: hls, 4: hls, 5: hls });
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

  it("adds a track to an existing package beside the tracks it has", () => {
    const existing = { ...NEW, packageExists: true, tracks: ["audio/it", "audio/EN", "sub/en"] };
    const plan = planJobs(SOURCE, existing, { 2: hls, 4: hls });
    expect(plan.problems).toEqual([]);
    expect(plan.jobs.map((j) => j.id)).toEqual(["audio-en-2", "sub-en-2"]);
    expect(plan.jobs[0].dependsOn).toBeUndefined();
    expect(plan.jobs[0].task).not.toHaveProperty("default");
  });

  it("makes an audio-only package from a track alone in its language", () => {
    const plan = planJobs(SOURCE, NEW, { 2: hls, 4: hls });
    expect(plan.jobs[0].task).toEqual({
      type: "hls",
      input: SOURCE.file,
      output: NEW.packageFolder,
      video: false,
      audio: { languages: ["eng"] },
      subtitles: false,
    });
    expect(plan.jobs.map((j) => j.id)).toEqual(["package", "sub-en"]);

    const shared = planJobs(SOURCE, NEW, { 1: hls });
    expect(shared.problems[0]).toContain("Italian audio shares it with another track");
    const orphan = planJobs(SOURCE, NEW, { 4: hls });
    expect(orphan.problems[0]).toContain("so the subtitles have one to join");
  });

  it("warns that packaging the video again rewrites an existing master", () => {
    const plan = planJobs(SOURCE, { ...NEW, packageExists: true, tracks: ["audio/it"] }, { 0: hls, 1: hls });
    expect(plan.warnings[0]).toContain("rewrites its master.m3u8");
    // the server refuses a folder the package has on disk unless replaced: the master is rewritten anyway
    expect(plan.jobs[1].task).toMatchObject({ name: "it", replace: true });
  });

  it("makes the first chosen track the default of a new package when the source's default is not chosen", () => {
    const plan = planJobs(SOURCE, NEW, { 0: hls, 2: hls, 3: hls });
    expect(plan.jobs.filter((j) => j.task.default).map((j) => j.id)).toEqual(["audio-en"]);
    const existing = planJobs(SOURCE, { ...NEW, packageExists: true, tracks: ["audio/it"] }, { 2: hls });
    expect(existing.jobs[0].task).not.toHaveProperty("default");
  });

  it("names extracted files apart from those already in the title's folder", () => {
    const plan = planJobs(SOURCE, { ...NEW, files: ["Severance - S01E03.EN.srt"] }, { 4: { hls: false, file: "srt" } });
    expect(plan.jobs[0].output).toBe("/lib/shows/Severance/s01/e03/Severance - S01E03.en.2.srt");
  });

  it("refuses an audio-only package for a language without a two-letter code", () => {
    const hawaiian = { ...SOURCE, streams: [{ ...SOURCE.streams[1], language: "haw", folder: "haw" }] };
    expect(planJobs(hawaiian, NEW, { 1: hls }).problems[0]).toContain("has no two-letter (ISO 639-1) code");
  });

  it("extracts files next to the package, named after the title and language", () => {
    const plan = planJobs(SOURCE, NEW, {
      0: { hls: false, file: "mp4" },
      2: { hls: false, file: "aac" },
      4: { hls: true, file: "srt" },
      5: { hls: false, file: "vtt" },
      6: { hls: false, file: "sup" },
    });
    const files = plan.jobs.filter((j) => j.kind === "file");
    expect(files.map((j) => j.output)).toEqual([
      "/lib/shows/Severance/s01/e03/Severance - S01E03.mp4",
      "/lib/shows/Severance/s01/e03/Severance - S01E03.en.m4a",
      "/lib/shows/Severance/s01/e03/Severance - S01E03.en.srt",
      "/lib/shows/Severance/s01/e03/Severance - S01E03.it.forced.vtt",
      "/lib/shows/Severance/s01/e03/Severance - S01E03.en.sup",
    ]);
    const clash = planJobs(SOURCE, NEW, { 4: { hls: false, file: "mks" }, 6: { hls: false, file: "mks" } });
    expect(clash.jobs.map((j) => j.output.split("/").at(-1))).toEqual(["Severance - S01E03.en.mks", "Severance - S01E03.en.2.mks"]);
    expect(files[1].task).toEqual({ type: "extract", input: SOURCE.file, output: files[1].output, stream: 2, codec: "aac" });
    expect(files[0].task).not.toHaveProperty("codec");
    expect(plan.jobs.find((j) => j.kind === "subtitles")?.id).toBe("sub-en");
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
    const plan = planJobs(SOURCE, NEW, { 0: hls, 1: hls, 4: { hls: false, file: "srt" } });
    const text = jobFileOf(plan, { group: titleLabel(SOURCE.title, "x"), labels: titleLabels(SOURCE.title) });
    expect(text).toContain("group: Severance S01E03\n");
    expect(text).toContain("defaults:\n  labels:\n    media: episode\n    show: Severance\n    season: \"1\"\n    episode: \"3\"\n");
    expect(text).toContain("  - id: audio-it\n    dependsOn:\n      - package\n    task:\n      type: hls-audio\n");
    expect(check(text).problems.filter((p) => p.severity === "error")).toEqual([]);
  });

  it("keeps a ${ in a path literal: the job file would read it as a variable", () => {
    const odd = { ...SOURCE, file: "/media/${weird}.mkv" };
    const text = jobFileOf(planJobs(odd, NEW, { 4: { hls: false, file: "srt" } }), { group: "g", labels: {} });
    expect(text).toContain("input: /media/$${weird}.mkv\n");
  });

  it("labels movies with their year", () => {
    const movie = { kind: "MOVIE" as const, title: "Arrival", year: 2016, show: null, season: null, episode: null };
    expect(titleLabel(movie, "x")).toBe("Arrival (2016)");
    expect(titleLabels(movie)).toEqual({ media: "movie", title: "Arrival", year: "2016" });
  });
});
