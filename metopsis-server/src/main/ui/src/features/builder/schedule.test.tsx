import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { scheduledFor } from "@/api/types";
import { atTime, presets } from "@/components/date-time-picker";
import { TooltipProvider } from "@/components/ui/tooltip";
import { jobsStore } from "@/store/jobs";
import { job } from "@/test/jobs";
import { Bound } from "./bound";
import { check } from "./model/problems";
import { fileJobKey, fromLocalInput, ScheduleSettings, toLocalInput } from "./panels/ScheduleSettings";
import { replaceText, useBuilder } from "./store";

const HEADER = "apiVersion: metopsis/v1\nkind: JobBatch\n";
const messages = (text: string) => check(text).problems.map((p) => `${p.severity}: ${p.message} @ ${p.path.join(".")}`);

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

describe("the date and time picker", () => {
  it("offers the next 02:00, tomorrow morning and an hour from now", () => {
    const now = new Date(2026, 11, 7, 23, 30);
    const [hour, tonight, tomorrow] = presets(now);
    expect(hour.at).toEqual(new Date(2026, 11, 8, 0, 30));
    expect(tonight.at, "02:00 has passed today: the next one").toEqual(new Date(2026, 11, 8, 2, 0));
    expect(tomorrow.at).toEqual(new Date(2026, 11, 8, 8, 0));
    expect(presets(new Date(2026, 11, 7, 1, 0))[1].at, "before 02:00: tonight's").toEqual(new Date(2026, 11, 7, 2, 0));
    expect(atTime(new Date(2026, 0, 31, 13, 45), "06:05")).toEqual(new Date(2026, 0, 31, 6, 5));
  });
});

describe("scheduling", () => {
  it("calls a queued job with a start ahead scheduled, and nothing else", () => {
    const now = Date.parse("2026-12-07T10:00:00Z");
    expect(scheduledFor({ status: "QUEUED", startAt: "2026-12-08T01:00:00Z" }, now)).toBe("2026-12-08T01:00:00Z");
    expect(scheduledFor({ status: "WAITING", startAt: "2026-12-08T01:00:00Z" }, now)).toBe("2026-12-08T01:00:00Z");
    expect(scheduledFor({ status: "QUEUED", startAt: "2026-12-07T09:00:00Z" }, now), "its time has come").toBeNull();
    expect(scheduledFor({ status: "RUNNING", startAt: "2026-12-08T01:00:00Z" }, now)).toBeNull();
    expect(scheduledFor({ status: "QUEUED", startAt: null }, now)).toBeNull();
  });

  it("writes the browser's local time with its offset, and reads any ISO time back", () => {
    const written = fromLocalInput("2026-12-08T02:00");
    expect(written).toMatch(/^2026-12-08T02:00:00[+-]\d{2}:\d{2}$/);
    expect(toLocalInput(written)).toBe("2026-12-08T02:00");
    expect(toLocalInput("not a time")).toBe("");
  });

  it("names a package job by its id in the file, and not its steps", () => {
    expect(fileJobKey(job("a", 1, { labels: { job: "package/master" } }))).toBe("package");
    expect(fileJobKey(job("b", 1, { labels: { job: "package/video-720p" } }))).toBeNull();
    expect(fileJobKey(job("c", 1, { labels: { job: "thumbs" } }))).toBe("thumbs");
  });

  it("checks startAt and after as the server reads them", () => {
    const file = `${HEADER}defaults:\n  startAt: 2026-12-08T02:00\n  after: [{ group: movie, job: package }, 0b7e6c0e-6d8a-4c1e-9a31-2f5d0c1e9b11]\njobs:\n  - id: a\n    startAt: 2026-12-08T02:00:00+01:00\n    task: { type: thumbnails, input: /a.mkv, output: /t }\n`;
    expect(messages(file)).toEqual([]);
    const bad = file.replace("startAt: 2026-12-08T02:00\n", "startAt: tomorrow\n").replace("{ group: movie, job: package }", "{ group: movie }");
    expect(messages(bad)).toContain('error: startAt: "tomorrow" is not a date and time such as 2026-12-08T02:00 @ defaults.startAt');
    expect(messages(bad)).toContain("error: after: { group: <batch>, job: <id in its file> } or a job id @ defaults.after.0");
  });

  it("sets a start time and waits for a job of another batch picked from the live list", () => {
    jobsStore.getState().merge([
      job("p1", 1, { group: "movie", labels: { job: "package/master" }, status: "RUNNING" }),
      job("p2", 1, { group: "movie", labels: { job: "package/video-720p" } }),
    ]);
    replaceText(`${HEADER}group: extras\njobs:\n  - id: thumbs\n    task: { type: thumbnails, input: /a.mkv, output: /t }\n`);
    vi.advanceTimersByTime(1000);
    render(
      <TooltipProvider>
        <Bound.Scope path={["jobs", 0]}>
          <ScheduleSettings />
        </Bound.Scope>
      </TooltipProvider>,
    );
    act(() => {
      fireEvent.click(screen.getByLabelText("Start at"));
    });
    act(() => {
      fireEvent.click(screen.getByRole("button", { name: "Tonight, 02:00" }));
    });
    expect(useBuilder.getState().text).toMatch(/\n {4}startAt: \d{4}-\d{2}-\d{2}T02:00:00[+-]\d{2}:\d{2}\n/);
    act(() => {
      fireEvent.click(screen.getByRole("button", { name: "Clear the date" }));
    });
    expect(useBuilder.getState().text).not.toContain("startAt");
  });
});
