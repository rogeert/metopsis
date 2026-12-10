import { describe, expect, it } from "vitest";
import { job } from "@/test/jobs";
import { batchesOf } from "./JobsBoard";

describe("jobs board batches", () => {
  it("groups by group, and ungrouped jobs by their dependency chain; active batches first", () => {
    const batches = batchesOf([
      job("a", 1, { group: "movie", status: "SUCCEEDED", updatedAt: "2026-12-06T10:05:00Z" }),
      job("b", 1, { group: "movie", status: "SUCCEEDED", dependsOn: ["a"], updatedAt: "2026-12-06T10:06:00Z" }),
      job("c", 1, { group: null, status: "RUNNING" }),
      job("d", 1, { group: null, status: "WAITING", dependsOn: ["c"] }),
      job("e", 1, { group: null, status: "FAILED" }),
    ]);
    expect(batches.map((b) => [b.group, b.jobs.map((j) => j.id), b.active])).toEqual([
      [null, ["c", "d"], true],
      ["movie", ["a", "b"], false],
      [null, ["e"], false],
    ]);
    expect(batches[0].counts).toEqual({ RUNNING: 1, WAITING: 1 });
    expect(batches[1].updatedAt).toBe("2026-12-06T10:06:00Z");
  });
});
