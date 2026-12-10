---
sidebar_position: 1
title: Overview
---

# Engine overview

`metopsis-engine` runs jobs inside your process. It is deliberately small:

- **One process, jobs in RAM.** There is no database, no lease and no worker protocol. The engine never
  writes anything to disk.
- **Persistence belongs to your application.** It happens through `JobListener`s, which receive every
  change of every job in order (see [Persistence](persistence)).
- **No restore after a restart.** A half-run FFmpeg job cannot be resumed, so resubmit whatever you want to
  run again.

## The vocabulary

| Concept | Type | Notes |
|---|---|---|
| What a job does, as data | `TaskPayload` (a record) | `FFmpegTask`, the HLS step payloads, or your own. Can be stored as JSON with `JsonPayloadCodec` |
| How it is done | `TaskHandler<P>` | Registered in a `TaskRegistry`. Must be **idempotent** (a retry runs it again) and **interruptible** (cancel, timeout and shutdown interrupt its thread) |
| A job to submit | `JobSpec` | Name, payload, priority, pool, retry policy, per-attempt timeout, labels, `startAt` |
| Jobs with dependencies | `JobGraph` | Nodes are kept in topological order; a cycle or an unknown key fails at `build()` |
| A job as it is now | `Job` | An immutable snapshot with `status`, `version`, `error`, `progress`… |
| Its state | `JobStatus` | `WAITING`, `QUEUED`, `RUNNING`, `SUCCEEDED`, `FAILED`, `CANCELLED`, `SKIPPED` |
| A change | `JobEvent` (sealed) | `Submitted`, `Queued`, `Started`, `Progressed`, `Retrying`, `Succeeded`, `Failed`, `Cancelled`, `Skipped`. Each carries the whole `Job` |
| A concurrency limit | pool | A named semaphore, such as `cpu=1` or `nvenc=3` |

## Lifecycle of a job

```
WAITING ──(dependencies succeeded, startAt reached)──► QUEUED ──(pool permit)──► RUNNING ──► SUCCEEDED
   │                                                                              │  ▲
   └─(a dependency failed or was cancelled)──► SKIPPED              (attempt failed, retries left)
                                                                                  ▼  │
                                                                     FAILED ◄─── Retrying (backoff)
```

- **Dispatching.** The dispatcher picks the ready job with the highest *effective* priority. Waiting jobs
  age, so no job starves. Ties go to the job queued first.
- **No polling.** The dispatcher sleeps until a job becomes ready, a permit is freed, or the next `startAt`
  arrives.
- **Every change goes through one lock** and is published as an event in the same step. Listeners therefore
  see each job's changes in order, and `Job.version` increases with each change.

## Memory is bounded

- **Finished jobs.** Those beyond `maxFinishedJobs` are forgotten, oldest first, but never one that an
  unfinished job depends on. Don't assume a finished job can still be found with `find()`.
- **Log lines.** Each job keeps its last `logLinesPerJob` lines.
- Anything that must outlive those limits is your listener's to keep.
