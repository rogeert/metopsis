import { describe, expect, it } from "vitest";
import { job } from "@/test/jobs";
import { createJobsStore } from "./jobs";

describe("jobs store", () => {
  it("keeps the highest version of each job, whatever the arrival order", () => {
    const store = createJobsStore();
    store.getState().merge([job("a", 3, { status: "RUNNING" })]);
    store.getState().snapshotLoaded([job("a", 2, { status: "QUEUED" }), job("b", 1)]);
    expect(store.getState().jobs.a.status).toBe("RUNNING");
    expect(store.getState().jobs.a.version).toBe(3);
    expect(store.getState().jobs.b.version).toBe(1);
    expect(store.getState().loaded).toBe(true);

    store.getState().merge([job("a", 4, { status: "SUCCEEDED" })]);
    expect(store.getState().jobs.a.status).toBe("SUCCEEDED");
  });

  it("an equal version does not replace, and nothing newer keeps the same object", () => {
    const store = createJobsStore();
    const first = job("a", 1, { name: "first" });
    store.getState().merge([first]);
    const before = store.getState().jobs;
    store.getState().merge([job("a", 1, { name: "second" })]);
    expect(store.getState().jobs).toBe(before);
    expect(store.getState().jobs.a.name).toBe("first");
  });

  it("within one batch the newest wins", () => {
    const store = createJobsStore();
    store.getState().merge([job("a", 2, { name: "new" }), job("a", 1, { name: "old" })]);
    expect(store.getState().jobs.a.name).toBe("new");
  });

  it("a failed snapshot is reported until one succeeds", () => {
    const store = createJobsStore();
    store.getState().snapshotFailed("HTTP 503");
    expect(store.getState().loadError).toBe("HTTP 503");
    expect(store.getState().loaded).toBe(false);
    store.getState().snapshotLoaded([]);
    expect(store.getState().loadError).toBeNull();
  });
});
