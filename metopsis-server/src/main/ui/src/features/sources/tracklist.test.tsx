import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { SourceView, StreamView } from "@/api/types";
import { TooltipProvider } from "@/components/ui/tooltip";
import { JobsPanel } from "@/features/builder/panels/JobsPanel";
import { SourcePanel } from "@/features/builder/panels/SourcePanel";
import { TEMPLATES } from "@/features/builder/model/templates";
import { replaceText } from "@/features/builder/store";
import { LONG_LIST, matches, TrackGroup } from "./TrackList";

const base = {
  codecLongName: null, title: null, isDefault: false, forced: false, channels: 2, channelLayout: "stereo", sampleRate: 48000, width: null,
  height: null, frameRate: null, hdr: false, textBased: true, bitRate: null, packageable: true, folder: null, language: null, extension: "srt",
} satisfies Partial<StreamView>;

const LANGUAGES = ["ita", "eng", "ara", "ces", "dan", "deu", "ell", "spa", "fin", "fra"];
/** Ten SubRip subtitles, one per language; the Italian one forced. */
const SUBS: StreamView[] = LANGUAGES.map((language, i) => ({
  ...base, index: 3 + i, kind: "SUBTITLE", position: i + 1, codec: "subrip", language, folder: language, forced: i === 0,
}));

const SOURCE: SourceView = {
  root: "inbox",
  path: "Shows/the.body.s01e02.mkv",
  file: "/media/inbox/Shows/the.body.s01e02.mkv",
  container: "Matroska",
  durationMillis: 3_173_000,
  sizeBytes: 1,
  bitRate: null,
  title: { kind: "EPISODE", title: "The Body", year: 2026, show: "The Body", season: 1, episode: 2 },
  streams: [
    { ...base, index: 0, kind: "VIDEO", position: 1, codec: "h264", width: 1920, height: 1080, textBased: false, extension: "mkv" },
    { ...base, index: 1, kind: "AUDIO", position: 1, codec: "eac3", language: "ita", textBased: false, extension: "eac3", isDefault: true },
    { ...base, index: 2, kind: "AUDIO", position: 2, codec: "eac3", language: "eng", textBased: false, extension: "eac3" },
    ...SUBS,
  ],
};

vi.mock("@/features/sources/probe", async (original) => ({
  ...(await original<typeof import("./probe")>()),
  useSourceProbe: (file: string | null) => ({ source: file === SOURCE.file ? SOURCE : null, error: null, loading: false }),
}));

// the library's answers, without a server: where the title goes, and that nothing is there yet
vi.mock("@/api/client", () => ({
  api: {
    POST: async (path: string) =>
      path === "/api/library:place"
        ? { data: { folder: "/lib/shows/The Body/S01", fileName: "The Body S01E02" } }
        : { data: { folder: "/lib/shows/The Body/S01", packageFolder: "/lib/shows/The Body/S01/E02/hls", fileName: "The Body S01E02", packageExists: false, tracks: [], files: [] } },
  },
}));

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

describe("a kind's track list", () => {
  function show(picked: number[], onChange = vi.fn()) {
    render(<TrackGroup kind="SUBTITLE" streams={SUBS} picked={picked} keyOf={(s) => s.index} onChange={onChange} />);
    return onChange;
  }

  it("says how many are picked, and a long one gets a filter and scrolls in a fixed height", () => {
    expect(SUBS.length).toBeGreaterThan(LONG_LIST);
    show([3, 4]);
    const group = screen.getByRole("region", { name: "Subtitles" });
    expect(within(group).getByText("2 of 10")).toBeTruthy();
    expect(within(group).getByRole("list", { name: "Subtitles" }).className).toContain("max-h-72");

    act(() => {
      fireEvent.change(screen.getByRole("textbox", { name: "Filter the subtitles" }), { target: { value: "dan" } });
    });
    expect(screen.getAllByRole("checkbox").map((c) => c.getAttribute("aria-label"))).toEqual(["Subtitle stream 7"]);
    act(() => {
      fireEvent.change(screen.getByRole("textbox", { name: "Filter the subtitles" }), { target: { value: "klingon" } });
    });
    expect(screen.getByText("No track matches “klingon”")).toBeTruthy();
  });

  it("a short one has neither", () => {
    render(<TrackGroup kind="SUBTITLE" streams={SUBS.slice(0, 3)} picked={[]} keyOf={(s) => s.index} onChange={vi.fn()} />);
    expect(screen.queryByRole("textbox")).toBeNull();
    expect(screen.getByRole("list", { name: "Subtitles" }).className).not.toContain("max-h-72");
  });

  it("All and None pick every track or none", () => {
    const onChange = show([3]);
    fireEvent.click(screen.getByRole("button", { name: "Every subtitles track" }));
    expect(onChange).toHaveBeenLastCalledWith(SUBS.map((s) => s.index));
    fireEvent.click(screen.getByRole("button", { name: "No subtitles track" }));
    expect(onChange).toHaveBeenLastCalledWith([]);
  });

  it("filters by language name or code, title, codec and flags", () => {
    expect(matches(SUBS[0], "italian")).toBe(true);
    expect(matches(SUBS[0], "ITA")).toBe(true);
    expect(matches(SUBS[0], "forced")).toBe(true);
    expect(matches(SUBS[0], "subrip")).toBe(true);
    expect(matches(SUBS[1], "forced")).toBe(false);
  });
});

describe("a source's jobs", () => {
  function open() {
    render(
      <TooltipProvider>
        <SourcePanel file={SOURCE.file} onClose={() => {}} />
      </TooltipProvider>,
    );
  }

  it("shows the title and the file at a glance, every subtitle picked", async () => {
    replaceText("");
    open();
    expect(screen.getByText("The Body S01E02")).toBeTruthy();
    for (const fact of ["H.264 1920×1080", "2 audio", "10 subtitles"]) expect(screen.getByText(fact)).toBeTruthy();
    expect(screen.getByText("10 of 10")).toBeTruthy();
    expect(await screen.findByRole("button", { name: /Create 1 job/ })).toBeTruthy();
  });

  it("an untouched starter draft is replaced without asking", async () => {
    replaceText(TEMPLATES[0].text);
    open();
    expect(await screen.findByRole("button", { name: /Create 1 job/ })).toBeTruthy();
    expect(screen.queryByRole("button", { name: /Replace the draft/ })).toBeNull();
  });

  it("a draft with jobs of its own: add to it, or replace it", async () => {
    replaceText("apiVersion: metopsis/v1\nkind: JobBatch\njobs:\n  - id: trailer\n    task: { type: thumbnails }\n");
    open();
    expect(await screen.findByRole("button", { name: /Add 1 job to the draft/ })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Replace the draft" })).toBeTruthy();
    expect(screen.getByText("The draft already has 1 job (trailer).")).toBeTruthy();
  });

  it("while a source is open the builder shows it alone, not the draft's jobs under it", () => {
    replaceText("apiVersion: metopsis/v1\nkind: JobBatch\njobs:\n  - id: trailer\n    task: { type: thumbnails }\n");
    vi.advanceTimersByTime(1000);
    render(
      <MemoryRouter initialEntries={[`/submit?source=${encodeURIComponent(SOURCE.file)}`]}>
        <TooltipProvider>
          <JobsPanel />
        </TooltipProvider>
      </MemoryRouter>,
    );
    expect(screen.getByRole("button", { name: "Close the source" })).toBeTruthy();
    expect(screen.queryByRole("navigation", { name: "Steps" })).toBeNull();
  });
});
