import { afterEach, expect, it } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import type { LogLineView } from "@/api/types";
import { LogLine } from "./LogLine";

afterEach(cleanup);

const line = (logger: string): LogLineView => ({
  sequence: 1, attempt: 1, level: "INFO", logger, message: "hello", at: "2026-12-06T10:00:00Z",
}) as LogLineView;

it("shows the logger of engine lines, not of FFmpeg lines", () => {
  render(<LogLine line={line("com.metopsis.jobs.engine")} />);
  expect(screen.getByText(/com\.metopsis\.jobs\.engine/)).toBeTruthy();
  cleanup();
  render(<LogLine line={line("com.metopsis.ffmpeg")} />);
  expect(screen.queryByText(/com\.metopsis\.ffmpeg/)).toBeNull();
  expect(screen.getByText(/hello/)).toBeTruthy();
});
