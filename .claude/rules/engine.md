---
paths:
  - "metopsis-engine/**"
---

# Engine rules

- **One process, jobs in RAM.** No store, no leases, no workers. Integrators persist through a
  `JobListener`; there is no restore after a restart (decided with the user, HANDOFF §4).
- `Job` changes only through its transition methods (they validate status and bump `version`).
  Never construct a modified `Job` by hand.
- `JobTable` is the only mutable job state, behind one lock. Every change goes through it, and it
  publishes the event together with the change, so listeners see changes in order. Never
  publish an event ad hoc; never call out (listeners, futures, runners) while holding its lock.
- Listeners run on their own virtual thread each (`EventPublisher`): a slow listener delays only
  itself. `close()` drains them, so the last states (FAILED "engine stopped before the job
  finished") reach every listener before it returns.
- Finished jobs beyond `maxFinishedJobs` are evicted oldest first, never one an unfinished job
  depends on. Code must not assume a finished job can still be found.
- Dispatch: `ReadyQueue` picks by effective priority (aging), ties by queue time, and waits for
  `notBefore` with a timed wait. No polling loops. Only the dispatcher acquires pool permits;
  a runner releases its permit before the outcome is recorded.
- Task payloads are records (data); behaviour lives in a `TaskHandler`. Handlers must be idempotent
  (a retry reruns them) and must react to interrupts (cancel, timeout, shutdown).
- Adding a task type end to end: use the `add-task-type` skill.
- `JobGraph` keeps nodes in topological order; cycles and unknown keys fail at `build()`.
- Job files: one `TaskReader` and one `TaskCompiler` per task type. The YAML format and its
  messages are a contract with the UI builder and users' files: change them deliberately.
- Engine tests avoid sleeps for ordering; use `whenDone`, `subscribe` and latches. `submit()`
  returns snapshots: a root job may already be RUNNING. Race-prone tests get a `@RepeatedTest`.
