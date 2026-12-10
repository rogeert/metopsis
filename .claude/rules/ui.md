---
paths:
  - "metopsis-server/src/main/ui/**"
---

# UI rules (`metopsis-server/src/main/ui`)

- React + Vite + TypeScript + **shadcn/ui**. Use shadcn components for everything they cover
  (data-table, badge, progress, dialog, sheet, tabs, charts, form, toast/sonner, command, …).
  Build a custom component only where shadcn has none, style it with shadcn tokens, and say so in
  a comment. Known custom ones: graphs (`@xyflow/react`, always through
  `components/graph/FlowCanvas`), YAML editor (CodeMirror, themed by tokens, no CodeMirror theme).
- State: **Zustand** (decided with the user, HANDOFF §4). One jobs store, filled from
  `GET /api/jobs` and patched by job id from the event stream; a snapshot only replaces one with a
  lower `version`. No second cache library.
- Live updates: **one** fetch-based SSE connection (`@microsoft/fetch-event-source`, so the bearer
  token can be sent) on `/api/events`. Reconnect resumes with `Last-Event-ID`; on `reset`, refetch.
  Don't poll for job state. (Job logs and pools have no stream: those two may poll, while visible.)
- API types are generated from the server's `openapi.json` (`openapi-typescript`); never hand-write
  DTO types. The UI's `src/api/openapi.json` is the committed contract; a server test fails when it
  drifts from what the server generates.
- The UI is built into the server's static resources by Maven; no separate deployable.
- Long lists (jobs) must stay smooth with thousands of rows: virtualize the table body.
- Layout: every page renders inside the app shell as `<Page>` (`Page.Header` with breadcrumb and
  `Page.Actions`, `Page.Body`). Page commands go in the palette with `useRegisterCommands`; a
  command's `run()` reads store state when it runs (`getState()`), never a store value captured at render (stable functions such as `navigate` are fine).
- Job builder: the YAML text is the only source of truth. Forms write through
  `useBuilder.getState().edit(doc => …)` (comment-preserving `model/yamlDoc.ts`), never by
  re-serializing an object; a cleared field removes its key so the server's defaults apply.
  New fields are `Bound.*` components under a `Bound.Scope`; new checks go in `model/problems.ts`
  with a path, so they show at the field, in the sidebar counts and in the YAML. The job editor
  is stepped: a new field goes on one step, and `stepOf` (`model/steps.ts`) must map its path to
  that step (a test per mapping), or a problem on it opens the wrong step. Say what it picks in
  `summarize` (`model/summary.ts`) when it matters at a glance: its step card shows it. Tracks
  are picked with `features/sources/TrackList.tsx` (`TrackGroup`, `VideoPick`), never a new list.
- A new task type needs: `TaskType`/`TASK_TYPES` and a `JOB_KINDS` entry with an icon
  (`kinds.ts`), its keys in `TASK_KEYS` (the server's `allowOnly` list), its form, `newJob`, and
  its checks; the pipeline graph and the add-job menu pick it up from there.
- Sources (`features/sources`) only browses; a file opens the builder with `?source=`. What a
  pick makes is the pure `plan.ts` (`planJobs`, `jobFileOf`), unit-tested. Tracks always come
  from the server's probe of the input (`StreamView`): never offer language codes or track
  numbers to type when the input can be read. Folder names, extensions and language
  folders come from the server (`StreamView.folder`, `.extension`, `PlacementView.tracks`); the browser only adds
  what the planner adds to them (`-forced`, `-2`), and passes the result as an explicit `name:`.
- Builder checks read values the way the server parser does (`Durations.parse`, `YamlNode.enumValue`
  aliases, rung names in any case): a browser check must never be stricter than the server. When
  they disagree, a passed dry run of the same text and variables allows the submit.
