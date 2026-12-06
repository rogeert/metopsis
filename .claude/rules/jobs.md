---
paths:
  - "metopsis-jobs/**"
  - "metopsis-jobs-spec/**"
---

# Job engine rules

- `Job` changes only through its transition methods (they validate status and bump `version`).
  Never construct a modified `Job` by hand.
- Every store write is compare-and-set on `version`. Engine code uses `update(...)` /
  `updateOwned(...)` (read-modify-CAS loops). `updateOwned` must be used for anything a worker does
  to a RUNNING job, so a worker that lost its lease can't overwrite the new owner.
- **Events are derived from the store change feed** (`JobEvent.fromChange`), never published ad
  hoc. A new state ⇒ map it in `fromChange`. Listeners on `JobStore.subscribe` must only enqueue:
  stores call them under locks.
- A new `JobStore` must pass the same tests as `InMemoryJobStore`, including two engines sharing
  one store, lease recovery and cross-worker cancel.
- Task payloads are records (data); behaviour lives in a `TaskHandler`. Handlers must be idempotent
  (at-least-once execution) and must react to interrupts (cancel, timeout, shutdown).
- Adding a task type end to end: use the `add-task-type` skill.
- `JobGraph` keeps nodes in topological order; cycles and unknown keys fail at `build()`.
- Engine tests use short leases/polls (see `JobEngineTest.config`). Avoid sleeps for ordering; use
  `whenTerminal` and latches. `submit()` returns snapshots: a root job may already be RUNNING.
