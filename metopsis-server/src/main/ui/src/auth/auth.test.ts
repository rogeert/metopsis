import { describe, expect, it } from "vitest";
import { safeReturnPath } from "./auth";

describe("return path after login", () => {
  const origin = "https://metopsis.example";

  it("keeps paths of this app, with query and hash", () => {
    expect(safeReturnPath("/jobs?status=FAILED#top", origin)).toBe("/jobs?status=FAILED#top");
    expect(safeReturnPath("/jobs/0b7e6c0e", origin)).toBe("/jobs/0b7e6c0e");
  });

  it("never leaves the origin", () => {
    for (const target of ["//evil.example/x", "/\\evil.example", "https://evil.example/", "javascript:alert(1)", "", 42, null]) {
      expect(safeReturnPath(target, origin)).toBe("/");
    }
  });
});
