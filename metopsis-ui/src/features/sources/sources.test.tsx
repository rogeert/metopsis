import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { useState } from "react";
import { afterEach, describe, expect, it } from "vitest";
import type { SourceView, StreamView } from "@/api/types";
import { PackageCard } from "./PackageCard";
import { defaultSelection, join, type PackageChoice } from "./plan";
import { initialDraft, titleOf } from "./TitleCard";

const base = {
  codecLongName: null, title: null, isDefault: false, forced: false, channels: 2, channelLayout: "stereo", sampleRate: 48000, width: null,
  height: null, frameRate: null, hdr: false, textBased: false, bitRate: null, packageable: true,
} satisfies Partial<StreamView>;

const SOURCE: SourceView = {
  root: "inbox",
  path: "movie.mkv",
  file: "C:\\media\\inbox\\movie.mkv",
  container: "Matroska",
  durationMillis: 1000,
  sizeBytes: 1,
  bitRate: null,
  title: null,
  streams: [
    { ...base, index: 0, kind: "AUDIO", position: 1, codec: "ac3", language: "ita", folder: "it", extension: "ac3" },
    { ...base, index: 1, kind: "AUDIO", position: 2, codec: "aac", language: "eng", folder: "en", extension: "m4a" },
    { ...base, index: 2, kind: "SUBTITLE", position: 1, codec: "hdmv_pgs_subtitle", language: "eng", folder: "en", extension: "sup", packageable: false },
  ],
};

afterEach(cleanup);

function Harness({ onChoice }: { onChoice(c: PackageChoice): void }) {
  const [choice, setChoice] = useState<PackageChoice>({ ...defaultSelection(SOURCE).package, enabled: true, audio: [] });
  onChoice(choice);
  return <PackageCard source={SOURCE} choice={choice} packageExists={false} onChange={setChoice} />;
}

describe("the package card", () => {
  it("keeps every pick when tracks are ticked in quick succession", () => {
    let latest = defaultSelection(SOURCE).package;
    render(<Harness onChoice={(c) => (latest = c)} />);
    act(() => {
      // both in one batch: the second click must see the first
      fireEvent.click(screen.getByRole("checkbox", { name: "Audio stream 0" }));
      fireEvent.click(screen.getByRole("checkbox", { name: "Audio stream 1" }));
    });
    expect(latest.audio).toEqual([0, 1]);
    act(() => {
      fireEvent.click(screen.getByRole("button", { name: "No audio track" }));
    });
    expect(latest.audio).toEqual([]);
  });

  it("does not let image subtitles into the package, and says why", () => {
    render(<Harness onChoice={() => {}} />);
    const pgs = screen.getByRole("checkbox", { name: "Subtitle stream 2" });
    expect(pgs).toHaveProperty("disabled", true);
    expect(pgs.closest("li")?.getAttribute("title")).toContain("would need OCR");
  });

  it("offers both ways of making the package", () => {
    render(<Harness onChoice={() => {}} />);
    expect(screen.getByRole("radio", { name: "One job" })).toBeTruthy();
    expect(screen.getByRole("radio", { name: "A job per track" })).toBeTruthy();
  });
});

describe("the title", () => {
  it("starts from the file's name without a guess, and says what is missing", () => {
    const library = { root: "/lib", packageFolder: "hls", templates: { movieFolder: "", movieFile: "", episodeFolder: "", episodeFile: "" }, sources: [] };
    const draft = initialDraft(SOURCE, library);
    expect(draft.mode).toBe("MOVIE");
    expect(draft.title).toBe("movie");
    expect(draft.customFolder).toBe("C:\\media\\inbox\\movie");
    expect(titleOf({ ...draft, mode: "EPISODE", show: "Severance", season: "1", episode: "" })).toEqual({ missing: "episode", message: "An episode number from 1" });
    expect(titleOf({ ...draft, year: "20x" })).toEqual({ missing: "year", message: "A year such as 2016" });
    expect(initialDraft(SOURCE, { ...library, root: null }).mode).toBe("CUSTOM");
  });

  it("joins paths with the server's separator", () => {
    expect(join("C:\\lib\\movie\\hls", "audio/it")).toBe("C:\\lib\\movie\\hls\\audio\\it");
    expect(join("/lib/movie/hls", "audio/it")).toBe("/lib/movie/hls/audio/it");
    expect(join("/lib/", "x.srt")).toBe("/lib/x.srt");
  });
});
