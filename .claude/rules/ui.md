---
paths:
  - "metopsis-ui/**"
---

# UI rules (metopsis-ui)

- React + Vite + TypeScript + **shadcn/ui**. Use shadcn components for everything they cover
  (data-table, badge, progress, dialog, sheet, tabs, charts, form, toast/sonner, command, …).
  Build a custom component only where shadcn has none, style it with shadcn tokens, and say so in
  a comment. Known custom ones: dependency graph (`@xyflow/react`), YAML editor (CodeMirror).
- Server state: TanStack Query. Live updates: one `EventSource` on `/api/events`, patching the
  query cache by job id. Reconnect relies on `Last-Event-ID`; don't poll.
- API types are generated from the server's `openapi.json` (`openapi-typescript`); never hand-write
  DTO types.
- The UI is built into the server's static resources by Maven; no separate deployable.
- Long lists (jobs) must stay smooth with thousands of rows: virtualize the table body.
