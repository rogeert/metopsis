import { describe, expect, it } from "vitest";
import { job } from "@/test/jobs";
import { parseVariables } from "@/lib/variables";
import { layers } from "./DependencyGraph";

describe("dependency layout", () => {
  it("puts each job one column right of its deepest dependency", () => {
    const depth = layers([
      job("video", 1),
      job("audio", 1),
      job("master", 1, { dependsOn: ["video", "audio"] }),
      job("thumbs", 1, { dependsOn: ["master"] }),
      job("late", 1, { dependsOn: ["audio", "thumbs"] }),
    ]);
    expect(Object.fromEntries(depth)).toEqual({ video: 0, audio: 0, master: 1, thumbs: 2, late: 3 });
  });

  it("ignores dependencies outside the shown jobs and survives a cycle", () => {
    expect(Object.fromEntries(layers([job("a", 1, { dependsOn: ["elsewhere"] })]))).toEqual({ a: 0 });
    const cyclic = layers([job("a", 1, { dependsOn: ["b"] }), job("b", 1, { dependsOn: ["a"] })]);
    expect(cyclic.size).toBe(2);
  });
});

describe("submit variables", () => {
  it("one name=value per line, without blanks and comments", () => {
    expect(parseVariables("out=/media/out\n\n  # note\n in=/media/in  \n")).toEqual(["out=/media/out", "in=/media/in"]);
  });
});
