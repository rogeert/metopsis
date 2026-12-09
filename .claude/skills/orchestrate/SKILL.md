---
name: orchestrate
description: Delivers a Metopsis feature end to end with the project's subagents - architect plans, engineers implement slices in parallel, test-runner checks, reviewer reviews, browser-verifier looks, docs-keeper documents - then commits. Use for any change spanning more than one or two files; small fixes stay in the main session.
argument-hint: "<what to build or change>"
---

# Orchestrate: `$ARGUMENTS`

You (the main session) are the orchestrator. Subagents cannot start subagents, so you hand out
every step with the Agent tool and keep the overview. Models are set per agent: opus for
judgement (`architect`, `metopsis-reviewer`, `ffmpeg-specialist`), sonnet for code
(`java-engineer`, `ui-engineer`, `browser-verifier`), haiku for mechanical work (`test-runner`,
`docs-keeper`). Give each agent a self-contained prompt: it does not see this conversation.

## 1. Plan
- Agent `architect` with the request, what the user said that matters, and anything already
  decided in this conversation. It returns slices with owners, files, dependencies and tests.
- Ask the user the plan's **Decisions for the user** (AskUserQuestion, one call, with the
  recommended option first). Do not re-ask what HANDOFF §4 settles.
- Tell the user the plan in a few lines before building.

## 2. Implement
- One agent per slice (`java-engineer`, `ui-engineer`, `ffmpeg-specialist`), the slice's text from
  the plan as its prompt, plus: "touch only these files; run your tests; report as your
  instructions say".
- Slices with no dependency between them run **in parallel** (several Agent calls in one message,
  in the background). A slice starts only after the slices it depends on are done (typically:
  model/engine → job file → API views → server (+ openapi refresh) → UI).
- Read each report. A slice that could not finish: fix the gap yourself if it is small, else send
  the agent back with the precise problem (`SendMessage` to the same agent keeps its context).

## 3. Test
- Agent `test-runner`: the modules touched (and `metopsis-it` tests for FFmpeg slices, the UI
  tests for UI slices).
- A failure goes back to the slice's owner with the runner's failure lines. At most two rounds;
  then take it over yourself.

## 4. Review
- Agent `metopsis-reviewer` on the whole diff, with a summary of what was built and why.
- Route each finding to the owning agent (or fix it yourself when trivial). Findings that would
  change decided behaviour (HANDOFF §4/§5) or are policy questions go to the user, not into code.
- Re-run `test-runner` on what the fixes touched.

## 5. See it (UI changes)
- Agent `browser-verifier` with the scenario to walk through (what to click, what should appear),
  light/dark and 390 px. Port 8091 only: 8080 is the user's own server.
- Look at the screenshots it lists yourself (Read the PNGs) before believing "looks fine".

## 6. Full build
- Agent `test-runner`: `mvn -B -o clean verify`. Note the per-module counts for the docs.

## 7. Docs
- Agent `docs-keeper` with: what changed (features, API, job-file keys), decisions made with the
  user (dated), new invariants, what was verified and how, what remains unverified, the test
  counts from step 6.

## 8. Commit and report
- `git status`; leave out files the user changed themselves and did not ask to commit
  (`metopsis-server/src/main/resources/application.yaml` holds their local `nvenc` pool; if a step
  had to touch that file, stage the change without their lines). Commit message ends with the
  attribution line the session requires. Committing asks for the user's approval.
- Report to the user: what they can do now, how it was verified, decisions taken, what is still
  unverified, and screenshots worth showing (SendUserFile).

## Working notes (hard-won on this machine)
- Windows + Git Bash: write long scripts to a file in the scratchpad and run them; heredocs
  mangle backslashes and `${`. Files may be CRLF: patch them line-ending aware.
- Before a full build, stop our own Vite (it locks lightningcss and breaks `npm ci`) and any of
  our servers on 8091. Never touch the process on 8080.
- Background servers need a long `timeout`; stop them (TaskStop) when done.
