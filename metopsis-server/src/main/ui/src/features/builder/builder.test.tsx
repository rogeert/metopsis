import { act, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TooltipProvider } from "@/components/ui/tooltip";
import { addJob, duplicateJob, removeJob, setTaskType } from "./actions";
import { Bound } from "./bound";
import { builderHistory, oncePerBurst, replaceText, undo, useBuilder } from "./store";
import { dryRunPassed } from "./submission";

const FILE = `apiVersion: metopsis/v1
kind: JobBatch
jobs:
  - id: stream
    task:
      type: hls
      input: in.mkv     # the source
      output: out
  - id: thumbs
    dependsOn: [stream]
    task: { type: thumbnails, input: in.mkv, output: thumbs }
`;

// undo groups the edits of 600 ms into one step: tests set the time between edits
beforeEach(() => {
  vi.useFakeTimers();
  replaceText(FILE);
  vi.advanceTimersByTime(1000);
  builderHistory.getState().clear();
});

afterEach(() => {
  vi.useRealTimers();
});

describe("job actions", () => {
  it("adds a job with a free id and opens it", () => {
    addJob("hls");
    const { text, job } = useBuilder.getState();
    expect(text).toContain("  - id: stream-2\n");
    expect(job).toBe(2);
  });

  it("removing a job drops the references to it", () => {
    removeJob(0);
    const { text } = useBuilder.getState();
    expect(text).not.toContain("stream");
    expect(text).toContain("  - id: thumbs\n    task:");
  });

  it("changing the task type keeps input and output", () => {
    setTaskType(0, "thumbnails");
    const { text } = useBuilder.getState();
    expect(text).toMatch(/type: thumbnails\n\s+input: in.mkv\n\s+output: out\n\s+every: 10s/);
  });

  it("undo brings back the text before an edit; quick edits are one step", () => {
    removeJob(1);
    vi.advanceTimersByTime(100);
    addJob("ffmpeg");
    vi.advanceTimersByTime(1000);
    expect(useBuilder.getState().text).not.toContain("thumbs");
    undo();
    expect(useBuilder.getState().text).toBe(FILE);
  });
});

describe("bound fields", () => {
  it("write through the YAML, keeping comments, and clearing removes the key", () => {
    render(
      <TooltipProvider>
        <Bound.Scope path={["jobs", 0]}>
          <Bound.Scope path={["task"]}>
            <Bound.Text name="input" label="Input" />
            <Bound.Text name="segmentDuration" label="Segments" />
          </Bound.Scope>
        </Bound.Scope>
      </TooltipProvider>,
    );
    const input = screen.getByLabelText("Input") as HTMLInputElement;
    expect(input.value).toBe("in.mkv");
    act(() => {
      fireEvent.change(input, { target: { value: "${in}/movie.mkv" } });
    });
    expect(useBuilder.getState().text).toContain("      input: ${in}/movie.mkv # the source\n");

    const segments = screen.getByLabelText("Segments");
    act(() => {
      fireEvent.change(segments, { target: { value: "4s" } });
    });
    expect(useBuilder.getState().text).toContain("      segmentDuration: 4s\n");
    act(() => {
      fireEvent.change(segments, { target: { value: "" } });
    });
    expect(useBuilder.getState().text).not.toContain("segmentDuration");
  });
});

describe("review fixes", () => {
  it("an edit right after undo is an undo step of its own", () => {
    addJob("hls");
    undo();
    expect(useBuilder.getState().text).toBe(FILE);
    vi.advanceTimersByTime(100);
    addJob("ffmpeg");
    vi.advanceTimersByTime(1000);
    undo();
    expect(useBuilder.getState().text).toBe(FILE);
  });

  it("oncePerBurst records the first call of a burst, and again after reset", () => {
    const calls: number[] = [];
    const burst = oncePerBurst((n: number) => calls.push(n), 600);
    burst(1);
    burst(2);
    burst.reset();
    burst(3);
    vi.advanceTimersByTime(700);
    burst(4);
    expect(calls).toEqual([1, 3, 4]);
  });

  it("duplicating a job gives the copy its own id and output folder", () => {
    duplicateJob(0);
    expect(useBuilder.getState().text).toContain("  - id: stream-copy\n");
    expect(useBuilder.getState().text).toContain("      output: out-copy\n");
  });

  it("entries keep values as typed and rename keys in place", () => {
    replaceText("apiVersion: metopsis/v1\nkind: JobBatch\nvars:\n  crf: 23 # quality\n  in: /media\njobs: []\n");
    render(
      <TooltipProvider>
        <Bound.Entries name="vars" label="Variables" />
      </TooltipProvider>,
    );
    const value = screen.getByLabelText("Value of crf");
    act(() => {
      fireEvent.focus(value);
      fireEvent.change(value, { target: { value: "1.0" } });
    });
    expect(useBuilder.getState().text).toContain('  crf: "1.0" # quality\n');
    const name = screen.getByLabelText("Name of crf") as HTMLInputElement;
    act(() => {
      fireEvent.change(name, { target: { value: "in" } });
      fireEvent.blur(name);
    });
    expect(name.value).toBe("crf");
    act(() => {
      fireEvent.change(name, { target: { value: "quality" } });
      fireEvent.blur(name);
    });
    expect(useBuilder.getState().text).toContain('vars:\n  quality: "1.0" # quality\n  in: /media\n');
  });

  it("a dry run passes only for the text and variables it ran on", () => {
    const builder = { text: "a", overrides: [] };
    const passed = { plan: {} as never, key: JSON.stringify(["a", []]) };
    expect(dryRunPassed(passed, builder)).toBe(true);
    expect(dryRunPassed(passed, { ...builder, text: "b" })).toBe(false);
    expect(dryRunPassed(passed, { ...builder, overrides: [{ name: "x", value: "1" }] })).toBe(false);
    expect(dryRunPassed({ plan: null, key: passed.key }, builder)).toBe(false);
  });
});
