import { describe, expect, it } from "vitest";
import { job } from "@/test/jobs";
import { fileJobOf, jobGraphOf, stepOf } from "./JobGraph";
import { layeredPositions, layers, wouldCycle } from "./layout";

const item = (id: string, ...dependsOn: string[]) => ({ id, dependsOn });

describe("layered layout", () => {
  it("puts each node one column right of its deepest dependency", () => {
    const depth = layers([item("video"), item("audio"), item("master", "video", "audio"), item("thumbs", "master"), item("late", "audio", "thumbs")]);
    expect(Object.fromEntries(depth)).toEqual({ video: 0, audio: 0, master: 1, thumbs: 2, late: 3 });
  });

  it("ignores dependencies outside the shown nodes and survives a cycle", () => {
    expect(Object.fromEntries(layers([item("a", "elsewhere")]))).toEqual({ a: 0 });
    expect(layers([item("a", "b"), item("b", "a")]).size).toBe(2);
  });

  it("centres a short column on the tallest one", () => {
    const at = layeredPositions([item("v1"), item("v2"), item("v3"), item("master", "v1", "v2", "v3")], { column: 100, row: 10 });
    expect(at.get("v1")).toEqual({ x: 0, y: 0 });
    expect(at.get("v3")).toEqual({ x: 0, y: 20 });
    expect(at.get("master")).toEqual({ x: 100, y: 10 });
  });

  it("finds the edge that would close a cycle", () => {
    const items = [item("a"), item("b", "a"), item("c", "b")];
    expect(wouldCycle(items, "c", "a")).toBe(true); // a would wait for c, which waits for a
    expect(wouldCycle(items, "a", "c")).toBe(false);
    expect(wouldCycle(items, "a", "a")).toBe(true);
  });
});

describe("live job graph", () => {
  const steps = [
    job("1", 1, { name: "Movie · video-720p", labels: { job: "movie/video-720p", step: "video-720p" }, status: "SUCCEEDED" }),
    job("2", 1, { name: "Movie · audio-it", labels: { job: "movie/audio-it", step: "audio-it" }, status: "RUNNING", progress: { percent: 40, detail: null } }),
    job("3", 1, { name: "Movie · master", labels: { job: "movie/master", step: "master" }, dependsOn: ["1", "2"], status: "WAITING" }),
    job("4", 1, { name: "Thumbs", dependsOn: ["3"], status: "WAITING" }),
  ];

  it("names HLS steps by their step and file job", () => {
    expect(stepOf(steps[0])).toBe("video-720p");
    expect(fileJobOf(steps[0])).toBe("movie");
    expect(stepOf(steps[3])).toBe("Thumbs");
    expect(fileJobOf(steps[3])).toBeUndefined();
  });

  it("draws dependencies, animating the ones into a running job", () => {
    const running = job("5", 1, { dependsOn: ["1"], status: "RUNNING" });
    const { nodes, edges } = jobGraphOf([...steps, running], "3");
    expect(nodes.find((n) => n.id === "3")?.data.current).toBe(true);
    expect(edges.map((e) => `${e.source}->${e.target}:${e.animated}`).sort()).toEqual(["1->3:false", "1->5:true", "2->3:false", "3->4:false"]);
  });
});

describe("vertical layout", () => {
  it("puts layers downwards and siblings across", () => {
    const at = layeredPositions([item("a"), item("b"), item("m", "a", "b")], { column: 100, row: 50 }, true);
    expect(at.get("a")).toEqual({ x: 0, y: 0 });
    expect(at.get("b")).toEqual({ x: 50, y: 0 });
    expect(at.get("m")).toEqual({ x: 25, y: 100 });
  });
});
