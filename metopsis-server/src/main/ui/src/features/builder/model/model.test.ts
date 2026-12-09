import { describe, expect, it } from "vitest";
import { check } from "./problems";
import { TEMPLATES } from "./templates";
import { isDuration } from "./jobFile";
import { appendIn, deleteIn, edit, moveItem, rangeAt, parse, renameKey, setIn } from "./yamlDoc";

const FILE = `apiVersion: metopsis/v1
kind: JobBatch
# the movie
jobs:
  - id: movie   # keep me
    task:
      type: hls
      input: in.mkv
      output: out
      audio:
        languages: [ita, eng]
`;

describe("yaml edits keep what they do not touch", () => {
  it("replaces a scalar and keeps comments and order", () => {
    const text = edit(FILE, (doc) => setIn(doc, ["jobs", 0, "task", "input"], "${in}/movie.mkv"));
    expect(text).toContain("# the movie\n");
    expect(text).toContain("  - id: movie # keep me\n");
    expect(text).toContain("      input: ${in}/movie.mkv\n");
    expect(text.indexOf("input:")).toBeLessThan(text.indexOf("output:"));
  });

  it("creates missing maps on the way, writes lists inline on request", () => {
    const text = edit(FILE, (doc) => {
      setIn(doc, ["jobs", 0, "task", "hardware"], "nvenc");
      setIn(doc, ["jobs", 0, "dependsOn"], ["a", "b"], { flow: true });
      setIn(doc, ["defaults", "timeout"], "6h");
    });
    expect(text).toContain("      hardware: nvenc\n");
    expect(text).toContain("    dependsOn: [ a, b ]\n".replace("[ a, b ]", "[a, b]"));
    expect(text).toContain("defaults:\n  timeout: 6h\n");
  });

  it("removes a key and the maps it leaves empty", () => {
    const text = edit(FILE, (doc) => deleteIn(doc, ["jobs", 0, "task", "audio", "languages"]));
    expect(text).not.toContain("audio");
  });

  it("quotes text YAML would read as something else", () => {
    const text = edit(FILE, (doc) => {
      setIn(doc, ["group"], "yes");
      setIn(doc, ["vars", "note"], "# not a comment");
    });
    expect(text).toContain('group: "yes"\n');
    expect(text).toContain('note: "# not a comment"\n');
  });

  it("grows jobs: [] into an indented list and moves items", () => {
    let text = edit("apiVersion: metopsis/v1\nkind: JobBatch\njobs: []\n", (doc) => {
      appendIn(doc, ["jobs"], { id: "a" });
      appendIn(doc, ["jobs"], { id: "b" });
    });
    expect(text).toContain("jobs:\n  - id: a\n  - id: b\n");
    text = edit(text, (doc) => moveItem(doc, ["jobs"], 1, 0));
    expect(text).toContain("jobs:\n  - id: b\n  - id: a\n");
  });

  it("refuses to edit text that does not parse", () => {
    expect(() => edit("jobs: [", () => {})).toThrow(/Fix the YAML first/);
  });

  it("finds the text of an entry, or of its nearest parent", () => {
    const doc = parse(FILE);
    const [from, to] = rangeAt(doc, ["jobs", 0, "task", "output"])!;
    expect(FILE.slice(from, to).trim()).toBe("output: out");
    const [pFrom] = rangeAt(doc, ["jobs", 0, "task", "ladder"])!;
    expect(FILE.slice(pFrom, pFrom + 4)).toBe("task");
  });
});

describe("problems", () => {
  const messages = (text: string) => check(text).problems.map((p) => `${p.severity}: ${p.message} @ ${p.path.join(".")}`);

  it("finds nothing wrong in any template", () => {
    for (const t of TEMPLATES) {
      expect(check(t.text).problems.filter((p) => p.severity === "error"), t.id).toEqual([]);
    }
  });

  it("points at the field: ids, dependencies, required keys", () => {
    const found = messages(`apiVersion: metopsis/v1
kind: JobBatch
jobs:
  - id: a
    dependsOn: [ghost, a]
    task: { type: hls, input: x }
  - id: a
    task: { type: thumbnails, input: x, output: y, every: soon }
`);
    expect(found).toContain("error: dependsOn: no job \"ghost\" @ jobs.0.dependsOn.0");
    expect(found).toContain("error: a cannot depend on itself @ jobs.0.dependsOn.1");
    expect(found).toContain("error: hls task: output is required @ jobs.0.task.output");
    expect(found).toContain('error: Id "a" is used twice @ jobs.1.id');
    expect(found).toContain('error: every: "soon" is not a duration (6s, 1h30m, 500ms) @ jobs.1.task.every');
  });

  it("finds a dependency cycle once", () => {
    const found = messages(`apiVersion: metopsis/v1
kind: JobBatch
jobs:
  - { id: a, dependsOn: [b], task: { type: ffmpeg, args: [-y] } }
  - { id: b, dependsOn: [a], task: { type: ffmpeg, args: [-y] } }
`);
    expect(found.filter((m) => m.includes("cycle"))).toEqual(["error: Dependency cycle: a → b → a @ jobs.0.dependsOn"]);
  });

  it("warns about variables the file does not define, not about env ones", () => {
    const found = messages(`apiVersion: metopsis/v1
kind: JobBatch
vars: { in: /media }
jobs:
  - id: a
    task: { type: thumbnails, input: "\${in}/a.mkv", output: "\${out}/\${env:HOME}" }
`);
    expect(found).toEqual(["warning: ${out} is not in vars: set it there or when submitting @ vars"]);
  });

  it("knows MPEG-TS carries H.264 only", () => {
    const found = messages(`apiVersion: metopsis/v1
kind: JobBatch
jobs:
  - id: a
    task: { type: hls, input: x, output: y, codec: hevc, segmentFormat: ts }
`);
    expect(found).toContain("error: MPEG-TS segments carry H.264 only: use fMP4 for HEVC or AV1 @ jobs.0.task.segmentFormat");
  });

  it("reports YAML syntax errors with their place", () => {
    const { value, problems } = check("jobs: [\n");
    expect(value).toBeNull();
    expect(problems[0].severity).toBe("error");
    expect(problems[0].range).toBeDefined();
  });
});

describe("review fixes: yaml edits", () => {
  it("renames a key in place, keeping its comment and position", () => {
    const text = edit("vars:\n  in: /media # the library\n  out: /hls\n", (doc) => {
      expect(renameKey(doc, ["vars"], "in", "source")).toBe(true);
      expect(renameKey(doc, ["vars"], "out", "source")).toBe(false);
    });
    expect(text).toBe("vars:\n  source: /media # the library\n  out: /hls\n");
  });

  it("removing the last key of a list item keeps the item, so indexes do not shift", () => {
    const text = edit("jobs:\n  - id: a\n  - id: b\n", (doc) => deleteIn(doc, ["jobs", 0, "id"]));
    expect(parse(text).toJS()).toEqual({ jobs: [{}, { id: "b" }] });
  });

  it("refuses to set past the end of a list", () => {
    expect(() => edit("jobs: []\n", (doc) => setIn(doc, ["jobs", 3, "id"], "x"))).toThrow(/has 0 items/);
  });

  it("a new number does not inherit the old one's formatting", () => {
    expect(edit("a: 1.50\n", (doc) => setIn(doc, ["a"], 2))).toBe("a: 2\n");
  });

  it("text that reads as a number is written quoted, so it stays text", () => {
    const text = edit("vars:\n  v: 1\n", (doc) => setIn(doc, ["vars", "v"], "1.0"));
    expect(parse(text).toJS()).toEqual({ vars: { v: "1.0" } });
  });
});

const job = (task: string, extra = "") => `apiVersion: metopsis/v1\nkind: JobBatch\n${extra}jobs:\n  - id: a\n    task: ${task}\n`;
const reported = (text: string, provided: string[] = []) => check(text, provided).problems.map((p) => `${p.severity}: ${p.message}`);

describe("review fixes: checks read values like the server", () => {
  it("durations: trimmed, any case, ISO-8601 with something after P", () => {
    for (const ok of ["6s", "6S", " 1H30m ", "500ms", "2.5", "PT6S", "pt1m", "P1D", "P1DT2H"]) expect(isDuration(ok), ok).toBe(true);
    for (const bad of ["p", "PT", "P1DT", "6 s", "s", "1h 30m", "-6s"]) expect(isDuration(bad), bad).toBe(false);
  });

  it("rungs and enums ignore case, read - as _ and know the aliases", () => {
    expect(reported(job("{ type: hls, input: i, output: o, ladder: [1080P, 720p] }"))).toEqual([]);
    expect(reported(job("{ type: hls, input: i, output: o, codec: AVC, segmentFormat: TS }"))).toEqual([]);
    expect(reported(job("{ type: hls, input: i, output: o, codec: HEVC, segmentFormat: MPEG-TS }"))).toEqual([
      "error: MPEG-TS segments carry H.264 only: use fMP4 for HEVC or AV1",
    ]);
    expect(reported(job("{ type: hls, input: i, output: o, codec: h265, segmentFormat: mpeg_ts }"))).toHaveLength(1);
  });

  it("whole-number keys refuse text, variables included", () => {
    expect(reported(job("{ type: thumbnails, input: i, output: o, width: '${w}' }", "vars: { w: 320 }\n"))).toEqual([
      'error: width must be a whole number, not "${w}"',
    ]);
    expect(reported(job("{ type: hls, input: i, output: o, audio: { bitrate: 1.5 }, hardware: { type: nvenc, device: x } }"))).toEqual([
      'error: bitrate must be a whole number, not "1.5"',
      'error: device must be a whole number, not "x"',
    ]);
  });

  it("dependsOn may be one id on its own", () => {
    const ff = "{ type: ffmpeg, args: [-version] }";
    const text = `apiVersion: metopsis/v1\nkind: JobBatch\njobs:\n  - id: a\n    task: ${ff}\n  - id: b\n    dependsOn: a\n    task: ${ff}\n  - id: c\n    dependsOn: nope\n    task: ${ff}\n`;
    expect(reported(text)).toEqual(['error: dependsOn: no job "nope"']);
  });

  it("variables: group and defaults count, names are trimmed, $${ is literal, submit-time values define them", () => {
    const text = job("{ type: ffmpeg, args: ['${ in }', '$${notvar}'] }", "group: ${batch}\ndefaults: { pool: '${pool}' }\nvars: { in: x }\n");
    expect(reported(text)).toEqual([
      "warning: ${batch} is not in vars: set it there or when submitting",
      "warning: ${pool} is not in vars: set it there or when submitting",
    ]);
    expect(reported(text, ["batch", " pool "])).toEqual([]);
  });
});
