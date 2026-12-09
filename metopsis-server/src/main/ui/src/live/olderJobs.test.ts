import { afterEach, describe, expect, it } from "vitest";
import { cleanup } from "@testing-library/react";
import { createJobsStore } from "@/store/jobs";
import { job } from "@/test/jobs";
import { instantKey, loadOlderJobs, oldestJobId } from "./olderJobs";

afterEach(cleanup);

const at = (n: number) => ({ createdAt: `2026-12-0${n}T10:00:00Z` });

describe("loadOlderJobs", () => {
  it("asks before the oldest loaded id and adds no duplicates", async () => {
    const store = createJobsStore();
    store.getState().snapshotLoaded([job("c", 1, at(3)), job("b", 1, at(2))]);
    let asked = "";
    const result = await loadOlderJobs(store, async (before) => {
      asked = before;
      return [job("b", 1, at(2)), job("a", 1, at(1))];
    }, 2);
    expect(asked).toBe("b");
    expect(Object.keys(store.getState().jobs).sort()).toEqual(["a", "b", "c"]);
    expect(result.done).toBe(false);
  });

  it("is done when a page is shorter than the limit", async () => {
    const store = createJobsStore();
    store.getState().snapshotLoaded([job("b", 1, at(2))]);
    const result = await loadOlderJobs(store, async () => [job("a", 1, at(1))], 500);
    expect(result.done).toBe(true);
  });

  it("keeps older pages when a reset snapshot arrives", async () => {
    const store = createJobsStore();
    store.getState().snapshotLoaded([job("b", 1, at(2))]);
    await loadOlderJobs(store, async () => [job("a", 1, at(1))], 1);
    store.getState().snapshotLoaded([job("b", 2, at(2))]);
    expect(Object.keys(store.getState().jobs).sort()).toEqual(["a", "b"]);
    expect(oldestJobId(store.getState().jobs)).toBe("a");
  });
});

describe("oldestJobId", () => {
  it("orders instants within one second by their fraction, not by string", () => {
    expect(instantKey("2026-12-01T10:00:00Z") < instantKey("2026-12-01T10:00:00.5Z")).toBe(true);
    expect(instantKey("2026-12-01T10:00:00.000001Z") > instantKey("2026-12-01T10:00:00Z")).toBe(true);
    const jobs = {
      a: job("a", 1, { createdAt: "2026-12-01T10:00:00.5Z" }),
      b: job("b", 1, { createdAt: "2026-12-01T10:00:00Z" }),
    };
    expect(oldestJobId(jobs)).toBe("b");
  });
});
