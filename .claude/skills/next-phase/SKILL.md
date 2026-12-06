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
4. Implement in vertical slices, each compiled and tested before the next:
   - new modules get a `pom.xml` (parent `metopsis-parent`), a `module-info.java` for libraries,
     an entry in the parent `<modules>` and `<dependencyManagement>`, and in `metopsis-bom`;
   - follow `CLAUDE.md` code rules and `.claude/rules/*`;
   - behaviour involving FFmpeg gets an integration test in `metopsis-it`.
5. Finish with `mvn verify`, then hand the diff to the `metopsis-reviewer` subagent and address its
   findings.
6. Update `HANDOFF.md` (module table, test counts, new invariants, roadmap) and the README module
   table.
7. Report: what was built, what was verified and how, what remains unverified, the next step.
