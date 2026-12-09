---
name: next-phase
description: Continue the Metopsis roadmap - pick the next phase from HANDOFF.md, plan it, implement it with tests, and update the handoff. Use when asked to proceed, continue, or start the next phase.
argument-hint: "[phase or module name]"
---

# Next phase

1. Read `HANDOFF.md` fully: §3 (unverified things), §4 (decisions), §5 (invariants), §7 (roadmap).
   If §3 still lists `mvn verify` as never run, run the `verify` skill first and fix the build.
2. Choose the phase: the argument if given, otherwise the first open item of §7.
3. Before writing code, state in a few lines: the modules touched, new dependencies (with why),
   public API sketch, and the tests that will prove it. Ask the user only about decisions that are
   theirs and not already settled in §4; otherwise proceed.
4. Build it with the `orchestrate` skill (`/orchestrate <the phase>`): the `architect` plans
   the slices, engineers implement and test them, `test-runner`, `metopsis-reviewer`,
   `browser-verifier` and `docs-keeper` follow. Phase specifics to pass on:
   - prefer a package in an existing module over a new module (four modules, decided with the
     user); a new library module needs the parent `<modules>`, `<dependencyManagement>` and
     `metopsis-bom` entries;
   - behaviour involving FFmpeg gets an `*IT` integration test in its module;
   - HANDOFF: module table, test counts, new invariants, the roadmap item marked done.
5. Report: what was built, what was verified and how, what remains unverified, the next step.
