# Metopsis — Handoff

Snapshot: 2026-12-06. Phases 0–5 of the plan are implemented. This file is the source of truth for
**status, decisions and next steps**; `CLAUDE.md` holds the working rules. Update both when things
change.

---

## 1. What this project is

A from-scratch rewrite of *metopsis* (Rogeert's Java FFmpeg media library) that:

- replaces the **Jaffree** dependency with its own FFmpeg CLI wrapper (`metopsis-core`);
- adds media recipes (ladders, hardware profiles, HLS/CMAF packaging);
- adds a **job engine** that can run in one JVM or across many workers sharing a store;
- adds **YAML job files** and a **CLI**;
- will add a **Spring Boot server** (REST + SSE), a **React + shadcn/ui monitoring UI** bundled in
  the server jar, and **CLI client mode**.

The original metopsis code (Lombok `@SuperBuilder`, polling scheduler, Jaffree) was studied and
deliberately **not** ported; see §5 for why.

---

## 2. Module status

| Module | Status | Notes |
|---|---|---|
| `metopsis-bom` | done | Parentless on purpose (no third-party version leakage) |
| `metopsis-core` | done | FFmpeg/FFprobe wrapper. Only dependency: SLF4J API. JPMS module `com.metopsis.core` |
| `metopsis-hls` | writer done | Master/media playlist model + RFC 8216 writer. **Parser not ported yet** |
| `metopsis-media` | done | Ladders, codec levels, hardware profiles, HLS plans, `HlsPackager` |
| `metopsis-jobs` | done | Engine, store SPI, in-memory store, FFmpeg/WriteFile tasks, `HlsJobs` bridge |
| `metopsis-jobs-spec` | done | YAML job files, compiler, JSON Schema, `JsonPayloadCodec` |
| `metopsis-cli` | local mode done | `run`, `validate`, `probe`; shaded `metopsis.jar`. No client mode yet |
| `metopsis-examples` | done | Probe, transcode, HLS ladder, jobs examples |
| `metopsis-it` | done | Integration tests against a real FFmpeg (lavfi-generated media) |
| `metopsis-library` | **todo** | Library scanning (commons-io monitor), HMAC-signed URLs, from old metopsis |
| `metopsis-api` | **todo** | REST DTOs + OpenAPI contract + Java client (java.net.http) |
| `metopsis-spring-boot-starter` | **todo** | Auto-config: engine, store, pools from `application.yaml`, Actuator, Micrometer |
| `metopsis-server` | **todo** | Spring Boot 4 app: REST + SSE + bundled UI, optional OIDC profile |
| `metopsis-ui` | **todo** | React + Vite + TS + shadcn/ui, built into the server's static resources |
| JDBC `JobStore` | **todo** | `SKIP LOCKED` claim, version CAS, LISTEN/NOTIFY change feed, `JsonPayloadCodec` |

Size: ~13k lines of Java. Test counts (2026-12-06, `mvn verify` green): core 36 (4 skipped on
Windows, see §3), hls 3, media 23, jobs 15, jobs-spec 10, cli 5 (real FFmpeg), integration 15.

---

## 3. Verification status — READ THIS FIRST

Phases 0–5 were written in browser sessions (JDK 21, FFmpeg 6.1, no Maven Central). On
**2026-12-06** the project moved to a local Windows 11 machine and **`mvn verify` ran green** with
**JDK 28-ea+27**, Maven 3.9.11 and **FFmpeg 8.0** (gyan.dev essentials build via Chocolatey).

**Verified locally (2026-12-06):**
- All parent-POM plugin/dependency versions resolve from Maven Central as written.
- JDK 28 EA: compiles with `-Xlint:all -Werror`; JPMS + Surefire patching works (no
  `useModulePath` change needed).
- FFmpeg 8: progress keys, `[level]` log prefixes, fatal-line detection, probing, HLS muxer
  options, single-pass and per-rendition packaging (all 15 integration tests).
- Group cancel kills the whole FFmpeg process tree on Windows, including through the Chocolatey
  shim (`ffmpeg.exe` shim → real `ffmpeg.exe` child).
- Shaded `metopsis.jar`: picocli parses `--help`, `--version`, `--set`, `--pool` (malformed value →
  exit 2), `--dry-run`, `--plain`; a real `run` of `examples/jobs/movie.yaml` produced a ladder that
  ffprobe reads back from `master.m3u8`.

**Fixed during that verification** (each with a test):
- FFmpeg 8 dropped the "C" column from `ffmpeg -filters`, so `Capabilities` saw no filters at all
  and the job-file compiler rejected every HLS job. The parser now accepts 2 or 3 flag columns.
- On Windows the HLS muxer locates the playlist directory with `strrchr('/')`, so backslash paths
  sent fMP4 `init*.mp4` into the process working directory. `FilePaths.argument(Path)` (core) now
  renders every path given to FFmpeg as absolute with `/`; `Input.of(Path)`, `Output.to(Path)` and
  `-hls_segment_filename` use it.
- `HlsRequest` normalizes `source`/`outputDirectory` to absolute paths so every derived path agrees.
- The CLI's `logback.xml` had `--` inside an XML comment: Logback failed to configure and dumped
  its status on **stdout** on every run.
- Tests that hard-coded Unix path strings now build their expectations per OS.

**Still unverified:**
1. **`ProcessExecutionTest` (4 tests) is skipped on Windows**: it needs `/bin/sh`. The `q` → SIGTERM →
   tree-kill escalation with a process that ignores `q` has therefore only run on Linux (in the
   sandbox). On Windows there is no SIGTERM (`destroy()` = `TerminateProcess`). The cancel path is
   covered by `JobsIT`, but not the escalation stages one by one. Run on Linux CI or port the test.
2. **Hardware profiles** (NVENC, VAAPI, QSV, VideoToolbox) and **libsvtav1**: option names come from
   FFmpeg documentation as remembered. Only CPU + H.264 ran end to end.
3. **HDR tone mapping** (zscale/tonemap) was never executed.
4. **Linux/macOS with FFmpeg 8**: the local machine is Windows; the GitLab CI (Linux) has not run.
5. Plugin/dependency versions resolve, but nobody checked for newer ones
   (`mvn versions:display-dependency-updates versions:display-plugin-updates`).

**Known rough edges (not fixed yet):** the CLI prints `✓ ✗ → …`; on a Windows console whose code
page is not UTF-8 (and when piped) they come out as `?`.

---

## 4. Decisions (made with the user; don't silently change)

| Topic | Decision |
|---|---|
| Java | **JDK 28** target (`StructuredTaskScope` final there, JEP 543). JDK 27 only has it as 7th preview. No `--enable-preview` |
| FFmpeg integration | **CLI process wrapper** (`ProcessBuilder`), not FFM/JavaCPP bindings |
| Jaffree scope | Replicate what it does but with a better design: file/URL I/O, filtergraphs, progress, ffprobe, capabilities. **Still todo**: stdin/stdout pipe adapters and frame-level (NUT) I/O; see §7 |
| Job topology | **Abstract**: one engine works in-memory, persistent, or distributed via the `JobStore` SPI |
| HLS encoding | **Configurable**: `SINGLE_PASS` (default, decode once + split) or `PER_RENDITION` |
| Library scanning / HMAC playlists | **Separate module** (`metopsis-library`) |
| Dependencies allowed | commons-io (library module), Lombok *if it makes sense* (decided **no**: records cover it, and it breaks on EA JDKs), jakarta.validation *where it makes sense* (server REST/config only) |
| Logging | **SLF4J 2 API** in libraries; Logback only in runnables (examples, CLI, server via Boot) |
| YAML | **SnakeYAML Engine** (YAML 1.2, safe loader), not Jackson. Keeps jobs-spec free of Jackson 2/3; the server will use Jackson 3 via Spring Boot 4 |
| CLI | picocli; **both modes**: local runner (done) and client of the server (todo) |
| UI | React + shadcn/ui (shadcn components first, custom only where shadcn has none), **bundled in the Spring Boot jar** |
| Live updates | **SSE** (server→browser), commands via REST |
| Auth | **Pluggable, off by default**; optional OIDC resource-server profile (Keycloak works), roles `viewer` / `operator` |

---

## 5. Design invariants (enforced by tests; keep them)

**Core**
- Commands are immutable records rendered to an **argument vector**, never a shell string.
- Options belong to their `Input`/`Output` (FFmpeg options apply to the *next* file).
- **Overwrite is always explicit** (`-y`/`-n`). Without it FFmpeg prompts on stdin and hangs.
  `FFmpeg.startArguments` (raw args) adds `-n` unless `-y`/`-n` is present, plus `-hide_banner` and
  `-loglevel level+info`.
- **Exit code 0 is not proof of success**: FFmpeg ≥ 6.1 exits 0 on some refusals (e.g. `-n` with an
  existing output) after logging at `fatal`. Any fatal/panic log line ⇒ `ExecutionResult.Failed`.
- Progress comes from `-progress pipe:1`, never from stderr scraping.
- Stop escalation: `q` on stdin → SIGTERM → kill of the process **tree**, each after the grace
  period. `Execution.close()` never leaves an FFmpeg running; a lazy shutdown hook covers JVM exit.
- Interrupting a thread in `await()`/`run()` stops FFmpeg, then rethrows `InterruptedException`.
- Streams are drained on virtual threads; listener exceptions are contained and logged once.
- Filtergraph values are escaped automatically (two levels, see `FilterEscaping`).

**Media**
- Planning is **pure** (no I/O): `HlsPlanner.plan(probe, request)` → `HlsPlan` (steps DAG).
- Ladders **never upscale**, respect display aspect (SAR), dedupe sizes keeping the smaller box's
  budget, scale bitrate by area used (floor 0.5) and codec factor (HEVC 0.6, AV1 0.5).
- Codec levels come from the H.264/HEVC/AV1 level tables; `CODECS` strings must be exact.
- A `HardwareProfile` owns decode flags, frame memory, scaler, deinterlacer and encoder together.
  Zero-copy pipelines must never get `-pix_fmt` or CPU filters.
- Both strategies produce **identical output** (layout and byte-identical `master.m3u8`). The master
  playlist is written from the plan, not by FFmpeg. Key frames forced on segment boundaries.

**Jobs**
- Jobs are **data**: a `TaskPayload` record + a `TaskHandler` resolved by type. No lambdas in jobs.
- `Job` is an immutable snapshot; transitions validate the current status and bump `version`.
  Stores accept **compare-and-set** writes only.
- Events are a **projection of the store's change feed** (`JobStore.subscribe`), so any node sees
  every worker's jobs. In-memory store notifies inside the per-key CAS, so per-job order holds.
- Claims carry a **lease**, renewed every lease/3; expired leases are recovered by any worker.
  Execution is **at-least-once**: handlers must be idempotent.
- Pools are per worker (semaphores). `video` steps go to the pool named after the hardware profile.
- Shutdown hands running jobs back to the queue **without** consuming an attempt.

**Jobs-spec**
- Strict keys ("did you mean"), all problems reported at once with exact paths.
- `hls` inputs are **probed at compile time** (they must exist then).
- In YAML flow style (`{…}`, `[…]`), values containing `${…}` must be quoted; the parser hints at it.

---

## 6. Things the old metopsis had that are intentionally NOT ported
Polling scheduler that requeued blocked jobs every tick; state mutated from three places; generic
state-machine framework; Lombok `@SuperBuilder` towers (`build()` vs `buildCommand()` bug left
`commandInstance` null in presets); shutdown hooks registered in constructors; `-pix_fmt yuv420p` on
NVENC; m3u8/HMAC/library code inside core; `future.cancel(true)` that never killed FFmpeg.

---

## 7. Next steps (prioritized)

### 7.0 Shake-down
1. ~~`/verify` green on JDK 28 EA + FFmpeg 8~~ — done 2026-12-06 (Windows), see §3.
2. ~~CLI dry run + picocli parsing with the shaded jar~~ — done 2026-12-06.
3. If you have an NVIDIA/Intel GPU: `HlsLadderExample <in> <out> nvenc` (and `hevc`) to validate
   the hardware option names. Fix in `metopsis-media/.../hardware/*`.
4. CLI glyph fallback for non-UTF-8 consoles (§3 "rough edges"); make `ProcessExecutionTest`
   runnable on Windows or get the Linux CI running.

### 7.1 Phase 6: server (`metopsis-api`, `-spring-boot-starter`, `-server`)
- Spring Boot 4.x, Jackson 3 (`tools.jackson`), jakarta.validation on DTOs/config properties.
- Starter: `metopsis.engine.pools.*`, `metopsis.ffmpeg.home`, store selection (`in-memory` | `jdbc`),
  binds `JobEngine`, `TaskRegistry`, `FFmpeg`, `FFprobe` beans; health indicator (FFmpeg found and
  version ≥ 8, engine running, pool usage); Micrometer gauges per pool + job counters.
- REST (`/api`):
  `GET /jobs?status=&group=&label=&limit=`, `GET /jobs/{id}`,
  `POST /jobs` (`application/yaml` job file or JSON),
  `POST /jobs:validate` (dry run: plans + graph, no submission),
  `POST /jobs/{id}/cancel`, `POST /groups/{group}/cancel`, `POST /jobs/{id}/retry`,
  `GET /jobs/{id}/log` (needs a log-tail store: add `JobLog` to the engine/handler context),
  `GET /pools`.
- SSE `GET /api/events`: `JobEvent.type()` as event name, job snapshot DTO as data; progress
  already throttled; ring buffer + `Last-Event-ID` resume.
- Security: off by default; profile `oidc` → resource server, `viewer` (GET) / `operator` (mutations).
- `springdoc` generates `openapi.json` at build time → TS types for the UI (`openapi-typescript`).
- Retry endpoint: a new `JobEngine.resubmit(JobId)` (copy spec, new id, same group).

### 7.2 Phase 7: CLI client mode
`metopsis jobs list|get|cancel|retry|logs -f`, `metopsis jobs submit -f batch.yaml [--wait]`,
kubectl-style contexts in `~/.config/metopsis/config.yaml`, output `-o table|json|yaml`, same exit
codes. Uses the `metopsis-api` Java client.

### 7.3 Phase 8: UI (`metopsis-ui`)
React + Vite + TS + **shadcn/ui** (custom components only where shadcn has none), TanStack Query,
one `EventSource` hook that patches the query cache.
- Jobs page: shadcn data-table (filters: status, group, pool; bulk cancel; progress bars).
- Job detail: progress/ETA/fps/speed, FFmpeg command, live log tail, retries, dependency graph
  (**custom**, `@xyflow/react` styled with shadcn tokens).
- Submit page: YAML editor (**custom**, CodeMirror + the bundled JSON Schema) + dry-run preview.
- Pools page: shadcn charts. Built by `frontend-maven-plugin` into the server's static resources.

### 7.4 Later
- `metopsis-library`: port library scanning + HMAC token URLs from old metopsis
  (`HmacTokenUtil`, `SecurePlaylistGenerator`), `FileAlterationMonitor` (commons-io) for NFS/SMB.
- `metopsis-hls` parser: port and simplify the old `m3u8` parser (drop reflection/`TypeToken`);
  use it to compute **measured** `BANDWIDTH` from real segment sizes.
- JDBC `JobStore` (PostgreSQL first) + `JsonPayloadCodec`.
- Core I/O adapters: stdin/stdout pipes (`Input.fromStream`, `Output.toStream`), with the progress
  channel moved off stdout when stdout carries media; then NUT frame I/O.
- HDR on GPU profiles (libplacebo/`tonemap_opencl`), HDR10 passthrough for HEVC/AV1, DASH manifests,
  a `transcode` task type, runtime (not compile-time) HLS planning for inputs produced by earlier
  jobs.
- When JDK 28 is GA: optional `StructuredTaskScope` inside the engine (no API change).

---

## 8. Where things are

```
pom.xml                                  parent: java.release=28, versions, enforcer, -Pformat, -Prelease
metopsis-core/…/core/                    FFmpeg, FFprobe, FFmpegBinary, Version, Capabilities
              …/core/command/            FFmpegCommand, Input, Output, Option, StreamSpecifier, GlobalOptions
              …/core/filter/             Filter, FilterChain, FilterGraph, Filters, FilterEscaping
              …/core/execution/          Execution, ExecutionOptions, ExecutionResult (sealed), Progress
              …/core/probe/              ProbeResult, StreamInfo (sealed), VideoStream, …
              …/core/internal/process/   ProcessExecution (supervision), parsers, ProcessReaper
metopsis-hls/                            MasterPlaylist, MediaPlaylist, Rendition, VariantStream, PlaylistWriter
metopsis-media/…/media/                  VideoCodec, CodecLevel, Requirements
              …/hardware/                HardwareProfile (sealed): Cpu, Nvenc, Vaapi, Qsv, VideoToolbox
              …/ladder/                  Ladder, Rung, LadderPlanner, VideoRendition
              …/packaging/               HlsRequest, HlsPlanner, HlsPlan, PackagingStep, HlsPackager
metopsis-jobs/…/jobs/                    JobEngine, Job, JobSpec, JobGraph, JobEvent, EngineConfig, RetryPolicy
              …/store/                   JobStore SPI, InMemoryJobStore, JobChangeListener
              …/task/                    TaskPayload, TaskHandler, TaskRegistry, FFmpegTask, WriteFileTask
              …/media/                   HlsJobs (plan → graph)
metopsis-jobs-spec/…/spec/               JobFileParser, JobFileCompiler, JobFile, codec/JsonPayloadCodec
                   resources/…/metopsis-v1.schema.json
metopsis-cli/…/cli/                      Main, Run/Validate/ProbeCommand, BatchRunner, ProgressView
examples/jobs/movie.yaml                 annotated job file
.gitlab-ci.yml                           needs a JDK 28 EA image (JAVA_IMAGE variable) and FFmpeg 8
```

---

## 9. Environment for local work
- JDK 28 EA, Maven 3.9+, FFmpeg 8.x with `ffmpeg` and `ffprobe` in the same directory
  (`METOPSIS_FFMPEG_HOME`, `-Dmetopsis.ffmpeg.home`, or `PATH`).
- `mvn verify -pl '!metopsis-it'` runs without FFmpeg; tests needing FFmpeg skip themselves.
- Node 22+ for the UI phase.
- **This Windows machine**: `java` on PATH is JDK 25; JDK 28 EA lives in
  `C:\Users\roger\.jdks\openjdk-ea-28-ea+27-2330`. Build with
  `JAVA_HOME` pointing there (the enforcer rejects < 28). FFmpeg 8.0 comes from Chocolatey
  (`C:\ProgramData\chocolatey\bin`, shims). git: LF line endings pinned by `.gitattributes`.
