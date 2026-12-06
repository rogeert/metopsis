---
name: add-task-type
description: Checklist for adding a new job task type (e.g. transcode, transcribe) end to end across metopsis-jobs, metopsis-jobs-spec, the JSON schema, the codec, the CLI and docs.
argument-hint: "<type-name>"
---

# Add a task type: `$ARGUMENTS`

Do every step; a type that is missing from one layer fails in a confusing place later.

1. **Payload** (`metopsis-jobs/.../task/`): an immutable record implementing `TaskPayload`, with a
   `TYPE` constant and only serializable fields (paths, strings, numbers, lists, `Optional`,
   `Duration`). No behaviour.
2. **Handler**: `TaskHandler<P>`. Idempotent (outputs overwritten on rerun), reacts to interrupts,
   reports progress via `TaskContext.reportProgress`, throws on failure (message becomes the job
   error). If it runs FFmpeg, reuse `FFmpeg.run`/`runArguments` so cancel/timeout stop the process.
   Register it in `TaskRegistry.withBuiltIns` if it is built-in.
3. **Codec** (`metopsis-jobs-spec/.../codec/JsonPayloadCodec`): register encode/decode for the type,
   plus a round-trip test.
4. **Job file** (`JobFileParser`): add the case in `task(...)` with `allowOnly(...)` listing every
   key, typed accessors, defaults, and path-precise problems. Add a `JobFile.TaskDefinition` record.
5. **Compiler** (`JobFileCompiler`): turn the definition into one job (`single(...)`) or a sub-graph,
   choosing the pool deliberately (heavy video work → hardware pool).
6. **JSON Schema** (`metopsis-v1.schema.json`): new `$defs/<type>Task` and a `oneOf` entry. Keep it
   in sync with `allowOnly`.
7. **Tests**: parser (happy path + unknown key + missing required + bad value), codec round-trip,
   and an integration or CLI test that runs it for real.
8. **Docs**: README task list, `examples/jobs/movie.yaml` if useful, `HANDOFF.md`.
