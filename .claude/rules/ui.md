---
paths:
  - "metopsis-ui/**"
---

# UI rules (metopsis-ui)

- React + Vite + TypeScript + **shadcn/ui**. Use shadcn components for everything they cover
  (data-table, badge, progress, dialog, sheet, tabs, charts, form, toast/sonner, command, …).
  Build a custom component only where shadcn has none, style it with shadcn tokens, and say so in
  a comment. Known custom ones: dependency graph (`@xyflow/react`), YAML editor (CodeMirror).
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
