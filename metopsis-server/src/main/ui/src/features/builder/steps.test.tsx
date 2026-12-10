import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TooltipProvider } from "@/components/ui/tooltip";
import { revealProblem, setTaskType } from "./actions";
import { jobsOf } from "./model/jobFile";
import { check } from "./model/problems";
import { stepOf, stepsFor } from "./model/steps";
import { summarize } from "./model/summary";
import { JobsPanel } from "./panels/JobsPanel";
import { builderHistory, replaceText, useBuilder } from "./store";

const FILE = `apiVersion: metopsis/v1
kind: JobBatch
jobs:
  - id: movie
    pool: nvenc
    task:
      type: hls
      input: \${in}/films/heat.mkv
      output: /lib/movies/Heat (1995)/hls
      audio: { tracks: [1, 3], bitrate: 192 }
      subtitles: false
      ladder: [1080p, 720p]
      hardware: { type: nvenc, speed: quality }
      encryption: aes-128
`;

beforeEach(() => {
  vi.useFakeTimers();
  replaceText(FILE);
  vi.advanceTimersByTime(1000);
  builderHistory.getState().clear();
  useBuilder.getState().openJob(0);
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

function renderPanel() {
  return render(
    <MemoryRouter>
      <TooltipProvider>
        <JobsPanel />
      </TooltipProvider>
    </MemoryRouter>,
  );
}

describe("the steps of a job", () => {
  it("are five for an HLS package and three for the other tasks", () => {
    expect(stepsFor("hls").map((s) => s.id)).toEqual(["task", "source", "encoding", "packaging", "run"]);
    expect(stepsFor("extract").map((s) => s.id)).toEqual(["task", "settings", "run"]);
    expect(stepsFor(undefined).map((s) => s.id)).toEqual(["task", "settings", "run"]);
  });

  it("each field belongs to the step that shows it", () => {
    expect(stepOf(["id"], "hls")).toBe("task");
    expect(stepOf(["task", "type"], "hls")).toBe("task");
    expect(stepOf(["task", "input"], "hls")).toBe("source");
    expect(stepOf(["task", "audio", "tracks", 0], "hls")).toBe("source");
    expect(stepOf(["task", "audio"], "hls")).toBe("source");
    expect(stepOf(["task", "audio", "bitrate"], "hls")).toBe("encoding");
    expect(stepOf(["task", "audio", "languages"], "hls")).toBe("encoding");
    expect(stepOf(["task", "hardware", "device"], "hls")).toBe("encoding");
    expect(stepOf(["task", "encryption"], "hls")).toBe("packaging");
    expect(stepOf(["task", "segmentDuration"], "hls")).toBe("packaging");
    expect(stepOf(["task", "unknownKey"], "hls")).toBe("source");
    expect(stepOf(["task", "stream"], "extract")).toBe("settings");
    expect(stepOf(["pool"], "hls")).toBe("run");
    expect(stepOf(["after", 0, "group"], "hls")).toBe("run");
    expect(stepOf(["dependsOn"], "thumbnails")).toBe("run");
  });
});

describe("a job's overview", () => {
  it("says in a line per step what was picked", () => {
    const job = jobsOf(check(FILE).value)[0];
    expect(summarize(job).map((i) => [i.step, i.label, i.value])).toEqual([
      ["task", "Job", "Video stream (HLS)"],
      ["task", "Id", "movie"],
      ["source", "Content", "video · 2 audio"],
      ["source", "Input", "heat.mkv"],
      ["source", "Output", "/lib/movies/Heat (1995)/hls"],
      ["encoding", "Video", "H.264 on NVIDIA · 1080p, 720p"],
      ["encoding", "Audio", "AAC 192 kb/s · 2 channels"],
      ["packaging", "Segments", "fMP4 of 6s · AES-128"],
      ["run", "Runs", "pool nvenc"],
    ]);
  });

  it("marks what a job still needs", () => {
    const job = jobsOf(check("apiVersion: metopsis/v1\nkind: JobBatch\njobs:\n  - id: x\n    task: { type: extract }\n").value)[0];
    const unset = summarize(job).filter((i) => i.unset).map((i) => i.label);
    expect(unset).toEqual(["Input", "Output", "Stream"]);
  });
});

describe("the job editor", () => {
  it("shows the overview and one step at a time, and Next goes to the following step", () => {
    renderPanel();
    const steps = screen.getByRole("navigation", { name: "Steps" });
    expect(within(steps).getByText("heat.mkv")).toBeTruthy();
    // the Task step: the task type and the id, not the ladder
    expect(screen.getByText("HLS package")).toBeTruthy();
    expect(screen.queryByText("Ladder")).toBeNull();

    act(() => {
      fireEvent.click(screen.getByRole("button", { name: /Next: Source/ }));
    });
    expect(useBuilder.getState().step).toBe("source");
    expect(screen.getByText("What to package")).toBeTruthy();
    expect(screen.queryByText("HLS package")).toBeNull();
    expect(screen.getByRole("button", { name: /Source/, current: "step" })).toBeTruthy();
  });

  it("a step card says what is picked in it and opens it", () => {
    renderPanel();
    act(() => {
      fireEvent.click(within(screen.getByRole("navigation", { name: "Steps" })).getByText("fMP4 of 6s · AES-128"));
    });
    expect(useBuilder.getState().step).toBe("packaging");
    expect(screen.getByText("Segment duration")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Next: Run" })).toBeTruthy();
  });

  it("a problem opens the step of its field", () => {
    replaceText(FILE.replace("bitrate: 192", "bitrate: loud"));
    vi.advanceTimersByTime(1000);
    const problem = check(useBuilder.getState().text).problems.find((p) => p.path.join(".") === "jobs.0.task.audio.bitrate");
    expect(problem).toBeTruthy();
    act(() => revealProblem(problem!));
    expect(useBuilder.getState()).toMatchObject({ section: "jobs", job: 0, step: "encoding" });
    renderPanel();
    // the stepper counts the error on its step
    expect(screen.getByRole("button", { name: /Encoding\s*\(1 errors\)/ })).toBeTruthy();
  });

  it("falls back to the first step when the task type loses the one shown", () => {
    useBuilder.getState().setStep("encoding");
    renderPanel();
    act(() => setTaskType(0, "thumbnails"));
    expect(screen.getByRole("button", { name: /Task/, current: "step" })).toBeTruthy();
    act(() => {
      fireEvent.click(screen.getByRole("button", { name: /Next: Settings/ }));
    });
    expect(screen.getByText("Every")).toBeTruthy();
  });
});
