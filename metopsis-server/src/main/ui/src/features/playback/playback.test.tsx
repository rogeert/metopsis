import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { PlaybackPackageView } from "@/api/types";
import { appendLog, describeEvent, lifetimes, type LogEntry, MAX_LOG, packageOfMaster } from "./model";

// the page imports the player, which imports hls.js: not needed for the table
vi.mock("hls.js", () => ({ default: Object.assign(class {}, { Events: {}, isSupported: () => false }) }));
const { ChecksTable } = await import("./PlaybackPage");

afterEach(cleanup);

const pkg = (path: string): PlaybackPackageView => ({
  path,
  title: path,
  prefix: "movie",
  contentId: "123456",
  encrypted: false,
  modified: "2026-12-10T10:00:00Z",
});

describe("the player's event log", () => {
  it("counts fragment and key lines on their first line, and lists everything else", () => {
    let log: LogEntry[] = [];
    log = appendLog(log, { at: 0, kind: "info", text: "Master playlist" });
    log = appendLog(log, { at: 10, kind: "key", text: "Content key loaded" });
    log = appendLog(log, { at: 10, kind: "fragment", text: "Video segments loaded" });
    log = appendLog(log, { at: 20, kind: "key", text: "Content key loaded" });
    log = appendLog(log, { at: 20, kind: "fragment", text: "Audio segments loaded" });
    log = appendLog(log, { at: 30, kind: "fragment", text: "Video segments loaded" });
    log = appendLog(log, { at: 40, kind: "info", text: "Variant 1 selected" });
    log = appendLog(log, { at: 50, kind: "info", text: "Variant 1 selected" });
    expect(log.map((e) => [e.text, e.count ?? 1, e.at])).toEqual([
      ["Master playlist", 1, 0],
      ["Content key loaded", 2, 20],
      ["Video segments loaded", 2, 30],
      ["Audio segments loaded", 1, 20],
      ["Variant 1 selected", 1, 40],
      ["Variant 1 selected", 1, 50],
    ]);
  });

  it("keeps the last entries only", () => {
    let log: LogEntry[] = [];
    for (let i = 0; i < MAX_LOG + 5; i++) log = appendLog(log, { at: i, kind: "info", text: `e${i}` });
    expect(log).toHaveLength(MAX_LOG);
    expect(log[0].text).toBe("e5");
  });

  it("describes the hls.js events worth a line", () => {
    expect(describeEvent("hlsManifestParsed", { levels: [{ height: 360 }, { height: 720 }], audioTracks: [1, 2], subtitleTracks: [1] }, 5)?.text).toBe(
      "Master playlist: 2 variants (360p, 720p), 2 audio, 1 subtitles",
    );
    expect(describeEvent("hlsKeyLoaded", {}, 1)).toEqual({ at: 1, kind: "key", text: "Content key loaded" });
    expect(describeEvent("hlsFragLoaded", { frag: { type: "audio" } }, 1)?.text).toBe("Audio segments loaded");
    expect(describeEvent("hlsError", { fatal: true, details: "keyLoadError", response: { code: 403 } }, 1)).toEqual({
      at: 1,
      kind: "error",
      text: "Fatal: HTTP 403, keyLoadError",
    });
    expect(describeEvent("hlsError", { fatal: false, details: "bufferStalledError" }, 1)?.kind).toBe("warning");
    expect(describeEvent("hlsMediaAttached", {}, 1)).toBeNull();
  });
});

describe("a job's package", () => {
  const packages = [pkg("movies/Heat (1995)/hls/master.m3u8"), pkg("shows/S/s01/e01/hls/master.m3u8")];

  it("is found from the master playlist the job wrote, under the media root", () => {
    expect(packageOfMaster("/media", "/media/movies/Heat (1995)/hls/master.m3u8", packages)?.path).toBe("movies/Heat (1995)/hls/master.m3u8");
    expect(packageOfMaster("D:\\Media\\", "d:\\media\\shows\\S\\s01\\e01\\hls\\master.m3u8", packages)?.path).toBe("shows/S/s01/e01/hls/master.m3u8");
  });

  it("is none outside the media root or without one", () => {
    expect(packageOfMaster("/media", "/elsewhere/movies/Heat (1995)/hls/master.m3u8", packages)).toBeNull();
    expect(packageOfMaster("/media", "/media-other/movies/Heat (1995)/hls/master.m3u8", packages)).toBeNull();
    expect(packageOfMaster(null, "/media/movies/Heat (1995)/hls/master.m3u8", packages)).toBeNull();
  });
});

describe("link lifetimes", () => {
  it("stop at the server's maximum", () => {
    expect(lifetimes(7200).map((l) => l.value)).toEqual([300, 1800, 7200]);
  });
});

describe("the checks table", () => {
  it("says how many failed and marks each row", () => {
    render(
      <ChecksTable
        rows={[
          { name: "Master playlist", expected: "200, no file names", actual: "200", passed: true, detail: "4 URLs, all opaque" },
          { name: "Expired link", expected: "403", actual: "200", passed: false, detail: null },
        ]}
      />,
    );
    expect(screen.getByText("1 of 2 checks failed")).toBeTruthy();
    expect(screen.getByText("Pass")).toBeTruthy();
    expect(screen.getByText("Fail")).toBeTruthy();
    expect(screen.getByText("Expired link")).toBeTruthy();
  });

  it("says when all passed", () => {
    render(<ChecksTable rows={[{ name: "Plain file path", expected: "404", actual: "404", passed: true, detail: null }]} />);
    expect(screen.getByText("All 1 checks passed")).toBeTruthy();
  });
});
