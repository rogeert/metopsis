# Metopsis

**Transform your view.** A modern Java toolkit for FFmpeg-based media processing, built for Java 25 (LTS)
and FFmpeg 8.

> Status, decisions and roadmap: [`HANDOFF.md`](HANDOFF.md). Working rules for Claude Code:
> [`CLAUDE.md`](CLAUDE.md) and [`.claude/`](.claude).

## Modules

| Module | Status | What it is |
|---|---|---|
| `metopsis-bom` | ✅ | Version alignment for consumers (parentless on purpose) |
| `metopsis-core` | ✅ | Typed FFmpeg command model, filtergraphs, process supervision, progress, FFprobe. Zero dependencies besides the SLF4J API |
| `metopsis-hls` | ✅ | HLS playlist model, RFC 8216 writer, strict master parser and merge (tracks added to a package) |
| `metopsis-media` | ✅ | Ladders, codec levels, hardware profiles (CPU/NVENC/VAAPI/QSV/VideoToolbox), HLS/CMAF packaging plans |
| `metopsis-examples` | ✅ | Runnable probe / transcode / HLS packaging examples |
| `metopsis-it` | ✅ | Integration tests against a real FFmpeg; media generated with lavfi |
| `metopsis-jobs` | ✅ | Job engine: DAGs, resource pools, priority aging, retries, timeouts, cancel, events; store SPI with lease-based claiming (in-memory store included) |
| `metopsis-jobs-postgres` | ✅ | PostgreSQL job store: `SKIP LOCKED` claims, version CAS, `LISTEN`/`NOTIFY` change feed with resync after a reconnect, persisted job logs. Flyway migrations shipped inside the jar |
| `metopsis-jobs-spec` | ✅ | YAML job files (`metopsis/v1`): strict parsing with path-precise errors, variables, compilation to job graphs, JSON Schema, JSON payload codec |
| `metopsis-cli` | ✅ | `metopsis run / validate / probe` locally; `metopsis jobs / pools / config` against a server. One runnable jar |
| `metopsis-library` | ✅ (layout) | Movies and episodes: identity guessed from file names, output layout templates under a library root, browsing confined to source roots. Scanning and signed URLs are planned |
| `metopsis-api` | ✅ | Wire records of the REST/SSE API, no dependencies |
| `metopsis-client` | ✅ | Java client: REST calls and the resumable event stream (`java.net.http` + Jackson 3) |
| `metopsis-spring-boot-starter` | ✅ | Auto-configuration: FFmpeg, engine, store, pools from `application.yaml`, health, metrics |
| `metopsis-server` | ✅ | Spring Boot app: REST + SSE (`Last-Event-ID` resume), OpenAPI, optional OIDC (`viewer`/`operator`), serves the UI |
| `metopsis-ui` | ✅ | React/shadcn dashboard, built by Maven into the server jar: live jobs table, job detail with log and dependency graph, YAML submit with dry run, pools |

## Quick look

```java
FFmpegBinary binary = FFmpegBinary.locate().requireVersion(FFmpegBinary.MINIMUM_SUPPORTED);
ProbeResult probe = FFprobe.of(binary).probe(source);

FFmpegCommand command = FFmpegCommand.create()
    .global(g -> g.withOverwrite(true))
    .input(Input.of(source))
    .output(Output.to(target)
        .map(StreamSpecifier.video(0).fromInput(0))
        .map(StreamSpecifier.audio().fromInput(0).asOptional())
        .videoFilter(FilterChain.of(Filters.scale("min(1280,iw)", "-2")))
        .videoCodec("libx264").option("-crf", "21").pixelFormat("yuv420p")
        .audioCodec("aac").audioBitrate("160k"));

try (Execution execution = FFmpeg.of(binary).start(command, ExecutionOptions.defaults()
        .withTimeout(Duration.ofHours(2))
        .onProgress(p -> log.info("{}%", p.percentOf(probe.duration().orElseThrow()))))) {
  switch (execution.await()) {
    case ExecutionResult.Succeeded s -> publish(target);
    case ExecutionResult.Failed f -> log.error("exit {}: {}", f.exitCode(), f.errorSummary());
    case ExecutionResult.Cancelled c -> cleanup(target);
    case ExecutionResult.TimedOut t -> retryLater();
  }
}
```

## Packaging HLS (media)

```java
HlsPlan plan = HlsPlanner.plan(ffprobe.probe(source),
    HlsRequest.of(source, outputDir)
        .withHardware(HardwareProfile.nvenc())           // cpu | nvenc | vaapi | qsv | videoToolbox
        .withCodec(VideoCodec.HEVC)                      // H264 | HEVC | AV1
        .withAudio(AudioSettings.defaults().withLanguages("ita", "eng"))
        .withStrategy(PackagingStrategy.SINGLE_PASS));   // or PER_RENDITION

plan.video();     // renditions actually produced, with bitrates, VBV and codec levels
plan.warnings();  // e.g. bitmap subtitles skipped
plan.steps();     // DAG of FFmpeg commands and playlist writes: run here or in metopsis-jobs
HlsPackager.of(ffmpeg).run(plan);
```

- **Planning is pure** (no I/O): plans can be shown as a dry run, persisted with a job, or tested
  without FFmpeg.
- **Ladder fitting never upscales**, preserves display aspect (anamorphic sources included), and
  scales bitrate with the area actually used and with the codec (HEVC ×0.6, AV1 ×0.5).
- **Codec levels** come from the H.264/HEVC/AV1 level tables, so `CODECS` in the master playlist is
  exact; H.264 levels are also pinned on the encoder.
- **Hardware profiles** own decode flags, frame memory, scaler, deinterlacer and encoder together,
  so zero-copy GPU pipelines cannot be broken by a stray `-pix_fmt` or CPU filter.
- **Both strategies produce identical output** (`master.m3u8` byte-for-byte, same layout), with key
  frames forced on segment boundaries so renditions stay aligned.
- **Output layout** (as in the original metopsis):

  ```
  out/master.m3u8
  out/video/720p/playlist.m3u8, init.mp4, segment_00000.m4s ...
  out/audio/it/…   out/audio/en/…
  out/sub/it/playlist.m3u8, it.vtt      (forced: sub/it-forced)
  ```

  With MPEG-TS segments: `segment_00000.ts` and no `init.mp4`. A second track of one language is
  `it-2`; a track without a language is numbered.

  Each rendition is its own HLS output, also in single pass (one decode, split, N outputs).
- **The master playlist is written from the plan**, not by FFmpeg: language tags, display names,
  default/forced flags, audio and subtitle groups are consistent and include WebVTT subtitles.
- **Audio-only packages** (`HlsRequest.withVideo(false)`): one variant whose URI is the default
  audio playlist (`CODECS="mp4a.40.2"`), every kept language as a rendition; no video work at all.
- **Adding tracks to an existing package** (`HlsRequest.addTracks(source, package, AUDIO|SUBTITLES)`,
  `MasterMode.MERGE`): a dub or an `.srt` is encoded beside the package's tracks and the master is
  updated in place. The existing master is read by a strict parser (`metopsis-hls`: tags or
  attributes it does not model are refused with their line, never dropped), merged under a lock
  (in-JVM and an OS file lock on `.master.m3u8.lock`) and written atomically, so concurrent
  additions keep each other's tracks. A rerun replaces its rendition (same URI) instead of adding a
  second one. A merged subtitle playlist is timed to the package (an `.srt` has no duration), and
  subtitles are never switched on by default unless asked.

Not yet: HDR on GPU profiles (planning fails with a clear message; CPU tone-maps via zimg), HDR10
passthrough, DASH manifests, measured (rather than VBV-derived) `BANDWIDTH`.

## Running jobs (jobs)

```java
EngineConfig config = EngineConfig.defaults().withPool("cpu", 1).withPool("nvenc", 3);
try (JobEngine engine = JobEngine.start(config, new InMemoryJobStore(), TaskRegistry.withBuiltIns(ffmpeg))) {
  engine.addListener(event -> log.info("{} {}", event.type(), event.job().spec().name()));
  List<Job> jobs = engine.submit(HlsJobs.graph(plan, "title-4335"));   // or any JobGraph you build
  engine.whenTerminal(jobs.getLast().id()).join();
}
```

- **Jobs are data.** A job carries a `TaskPayload` record (e.g. `FFmpegTask` with the rendered
  arguments); each worker resolves a `TaskHandler` for it. That is what lets jobs be persisted and
  picked up by another machine.
- **One owner for state.** `Job` is an immutable snapshot whose transition methods validate the
  current status and bump `version`; the store only accepts compare-and-set writes. Two workers can
  never both move a job forward.
- **Topology-agnostic.** The engine talks only to `JobStore`: atomic `claim` with a lease, CAS
  updates, a dependents index, expired leases, and a change feed. The in-memory store implements
  exactly that contract; the PostgreSQL store (`metopsis-jobs-postgres`: `SKIP LOCKED` claim, `version`
  CAS, LISTEN/NOTIFY feed) is a second one, and any number of engines can share it. Tests run two
  engines on one store.
- **Resource pools** are per worker (semaphores): `cpu=1` because one x264 ladder already uses
  every core, `nvenc=3` for the card's session limit. Video steps go to the pool named after the
  hardware profile.
- **Scheduling:** dependencies (failed/cancelled ⇒ dependents skipped), priority with aging (no
  starvation), exponential-backoff retries, per-attempt timeouts.
- **Stopping:** cancel interrupts the job thread, which stops FFmpeg gracefully (`q` → SIGTERM →
  kill). Cancels requested on another node reach the owner at its next heartbeat. `close()` lets
  running jobs finish within the grace period, then hands them back to the queue without consuming
  an attempt. Crashed workers' jobs are recovered when their lease expires (at-least-once: handlers
  must be idempotent; ours overwrite their outputs).
- **Events are a projection of the store's change feed**, so a node sees jobs move on every worker
  (the UI server will stream these over SSE). `whenTerminal` works the same way.

### PostgreSQL store and job history (server, starter)

The server runs on the in-memory store by default. The `postgres` profile (`application-postgres.yaml`)
sets the store to PostgreSQL: set `METOPSIS_DB_URL`, `METOPSIS_DB_USER` and `METOPSIS_DB_PASSWORD`.
The same keys work for the starter in any application:

```yaml
metopsis:
  store:
    type: postgres                  # in-memory (default) | postgres, through Spring's DataSource
    postgres:
      migrate: true                 # Flyway, history table metopsis_schema_history; false: a DBA runs the migrations
    retention:
      finished-jobs: 30d            # 0 keeps finished jobs forever; applies to both stores
      check-every: 10m
  logs:
    persist: false                  # keep log lines in the database (postgres store only)
    levels:                         # logback-style: the longest dotted prefix wins, then root
      root: info
      com.metopsis.ffmpeg: warn     # FFmpeg's stderr: warnings and errors only, when persisted
```

- Finished jobs past `finished-jobs` are deleted with their persisted logs, never while an unfinished
  job depends on them. `logs.persist: true` with the in-memory store refuses to start.
- Log lines are dropped and counted when the database cannot keep up; FFmpeg is never held back.
- Logs are written under `com.metopsis.jobs.engine` (the engine), `com.metopsis.jobs.task.ffmpeg`
  (the FFmpeg command) and `com.metopsis.ffmpeg` (FFmpeg's own output).
- Limits: PgBouncer in transaction mode is not supported (it breaks `LISTEN`). Every node needs an
  NTP-synced clock. Each node holds one pooled connection for its change feed. The health indicator
  reports `changeFeed`, and it goes DOWN when the feed has been disconnected longer than a lease.

## Job files and the CLI (jobs-spec, cli)

```bash
mvn -q -pl metopsis-cli -am package -DskipTests
alias metopsis='java -jar metopsis-cli/target/metopsis.jar'

metopsis probe movie.mkv
metopsis validate -f examples/jobs/movie.yaml --set in=/media/in --set out=/media/out
metopsis run -f examples/jobs/movie.yaml --set in=/media/in --set out=/media/out --pool cpu=2
metopsis run -f examples/jobs/movie.yaml --dry-run
```

See [`examples/jobs/movie.yaml`](examples/jobs/movie.yaml) and
[`examples/jobs/add-tracks.yaml`](examples/jobs/add-tracks.yaml). Task types:

| Type | What it does |
|---|---|
| `hls` | a new package, expanded into one job per plan step; `video: false` makes it audio only, `audio: false` / `subtitles: false` leave those out; `video: { track: 2 }`, `audio: { tracks: [1, 3] }`, `subtitles: { tracks: [2] }` take exactly those tracks (1 is the first of its kind) |
| `hls-audio` | adds the audio of a file (a dub, a commentary) to an existing package: `audio/<name>/` plus the master updated in place |
| `hls-subtitles` | adds text subtitles (an `.srt`/`.ass` file, or a file's subtitle tracks) as WebVTT: `sub/<name>/` |
| `extract` | one stream of a file (`stream:` its index) to a file of its own; the extension picks the format: `.mka`/`.ac3`/`.m4a` audio, `.srt`/`.vtt`/`.ass` text subtitles, `.sup` PGS, `.mkv`/`.mp4` video. Copied, or `codec: aac` |
| `thumbnails` | one image every few seconds |
| `ffmpeg` | raw arguments, monitored |

Track jobs pick tracks with `track: 2` or `languages: [ita]`, and name them with `language`,
`name` (the folder: `it-dub` beside `it`), `title`, `default` and `forced` (subtitles). A folder the
package already has is refused at validation unless `replace: true`; two jobs of one file adding
the same folder, or a track job that does not depend on the job writing its package, are refused
too (both would race). An `extract` that cannot work is refused at validation with the fix: an
image subtitle to `.srt` needs OCR (extract it to `.sup` or `.mks`), DTS cannot be copied into
`.m4a` (`.dts`, `.mka`, or `codec: aac`).

**When jobs run**: `startAt: 2026-12-08T02:00:00+01:00` (or without an offset, in the server's time
zone) schedules a job, or in `defaults` the whole batch; a job with dependencies starts at the later
of its time and their success. `after: [{ group: movie-4335, job: package }]` (or a job id) makes a
job wait for a job of a batch already on the server; in `defaults` the whole batch waits. A job of
another batch that does not exist is refused at validation; if it fails or is cancelled, the
waiting jobs are skipped. A reused group name means its newest batch. The builder sets both under
"When it runs", picking the other batch's job from the live list. Highlights:

- **YAML 1.2** via SnakeYAML Engine's safe loader (no `no` → `false`, no object instantiation).
- **Strict and complete errors**: unknown keys with "did you mean", every problem at once with its
  path (`jobs[0].task.codec: unknown value 'h266'; expected one of [av1, avc, h264, h265, hevc]`).
- **Variables**: `vars:`, `${env:NAME}`, `--set name=value`; relative paths resolve against the
  file. In flow style (`{ ... }`, `[ ... ]`) quote values containing `${...}`.
- **Validation before work**: inputs are probed and every HLS plan is checked against the FFmpeg
  build at `validate`/compile time.
- **Editor support**: `metopsis-v1.schema.json` (in `metopsis-jobs-spec` resources), referenced from
  the example via `yaml-language-server`.
- **Exit codes**: 0 ok, 1 jobs failed, 2 invalid file/arguments, 3 environment, 130 interrupted
  (Ctrl+C cancels running jobs; FFmpeg finalizes outputs).
- **The PostgreSQL store** serializes payloads with `JsonPayloadCodec` (built-ins registered,
  applications register theirs).

### Client mode

The same jar drives a server. Contexts (kubectl style) live in `~/.config/metopsis/config.yaml`
(`$METOPSIS_CONFIG`); tokens are never stored, a context names the environment variable holding one.

```bash
metopsis config set-context local --server http://localhost:8080 --use
metopsis config set-context prod --server https://metopsis.example.com --token-env PROD_TOKEN

metopsis jobs submit -f examples/jobs/movie.yaml --wait     # follows the jobs; exit 1 unless all succeed
metopsis jobs submit -f movie.yaml --dry-run                # plans on the server, submits nothing
metopsis jobs list --status running,failed --group movies
metopsis jobs get <id>            metopsis jobs logs <id> -f
metopsis jobs cancel <id>         metopsis jobs cancel --group movies
metopsis jobs retry <id> --wait   metopsis pools
metopsis jobs list -o json        # -o table|json|yaml; json/yaml are the API records unchanged
```

The server is `--server`, then `--context`, then `$METOPSIS_SERVER`, then the current context; the
token `--token-env`, then the context's, then `$METOPSIS_TOKEN`. Paths in a submitted job file
resolve on the server, in its jobs directory. Exit codes are the local ones; 3 also covers an
unreachable server and rejected credentials.

Raw `ffmpeg` arguments get the same safety net as the command model: `-hide_banner`, a parseable
log level, and `-n` unless `-y`/`-n` is given. And because FFmpeg ends some refusals with exit
status 0 after logging at `fatal` (e.g. `-n` with an existing output), any fatal log line makes
the result `Failed` regardless of the exit code.

## The UI (ui, server)

The server serves the dashboard at `/`. It keeps one live connection (`/api/events`), so the jobs
table updates as jobs change; nothing polls for job state (the log tail and the pools page poll
while visible: they have no stream).

- **Jobs**: thousands of rows, virtualized; filter by status, group and name; cancel a selection or
  a whole group. Filters live in the URL, so a view can be shared. "Load older jobs" pages back
  from the oldest loaded job, 500 at a time.
- **Job**: state, progress, error, timings, the FFmpeg command, the log tail, and the batch's
  dependency graph. Each log line shows its logger in a muted prefix, unless it is FFmpeg's own.
- **Jobs board** (`/jobs?view=board`): the running batches as live graphs (one batch fills the
  page): each job's state,
  progress and pool on its node, arrows into running jobs animated, a failure visible where it
  stopped its batch; finished batches stay ten minutes, or on demand.
- **Job builder** (`/submit`): forms and YAML edit the same job file, side by side or alone.
  The YAML text is the source of truth: a form edits one key in place, so comments, key order
  and quoting survive. Every task type has its form: a package with video, audio or subtitles (or
  audio only), an audio track or subtitles added to a package (the file's packages offered in one
  click), thumbnails, FFmpeg. The jobs section opens on the pipeline as a graph: click a job to
  edit it, drag from one job to another to order them. Sections with error counts in the sidebar,
  templates, undo/redo, problems that jump to the field and the line, completion and lint from
  the job-file schema, folding, open/download, and a dry run that shows the server's plan (every
  job it would create as a graph with its pool, the HLS ladder and the output folders) before
  submitting. The draft stays in the browser.
- **Sources** (`/sources`): browse the server's source folders and pick a file: it opens in the
  job builder.
- **From a source, in the builder**: the file's tracks as the server reads them (codec,
  language, channels, resolution, default/forced, text or image subtitles), nothing guessed.
  Tick the video, audio and subtitle tracks, choose **One job** (one package, one pass over the
  source), **A job per track** (each can fail or be retried alone) or **Files** (each track
  extracted), and add the jobs to the file. The output folder is the library's folder for the
  title the file name suggests (editable), and a package already there is added to, never
  packaged over by mistake. Any HLS, track or extract job whose input is a file of a source
  folder lists that file's tracks to pick from; the language filter shows only when it cannot.
- **Ctrl+K**: commands of the current page, navigation, and jobs by name.
- **Pools**: permits in use per pool.

Sources and the library are configured in the server's `application.yaml`:

```yaml
metopsis:
  server:
    sources:                      # the only folders the UI can browse and probe
      - name: inbox
        path: D:/Media/inbox
    library:
      root: D:/Media/library      # unset: outputs are chosen by hand
      package-folder: hls         # "" puts the package in the title's folder
      templates:                  # checked at startup; quoted: { } and [ ] are YAML syntax
        movie-folder: "movies/{title}[ ({year})]"
        movie-file: "{title}[ ({year})]"
        episode-folder: "shows/{show}/s{season:00}/e{episode:00}"
        episode-file: "{show} - S{season:00}E{episode:00}"
```

Templates take `{title}`, `{year}` (movies) and `{show}`, `{year}`, `{season}`, `{episode}`,
`{title}` (episodes); `{season:00}` pads; `[ ... ]` is left out when a field in it is unknown.
Values cannot add folders (`AC/DC` becomes `AC-DC`) and characters Windows refuses are dropped.

Under the `oidc` profile the UI logs in by itself (authorization code + PKCE, a public client):
register a client (default id `metopsis-ui`, `METOPSIS_OIDC_UI_CLIENT_ID`) with
`<server>/callback` as redirect URI and `<server>/` as post-logout URI. Tokens stay in the tab's
sessionStorage.

UI development: start the server (`java -jar metopsis-server/target/metopsis-server-*-exec.jar`),
then `cd metopsis-ui && npm ci && npm run dev` (Vite on :5173, `/api` proxied to :8080). The API
types are generated from the committed `metopsis-ui/src/api/openapi.json`; after an API change,
refresh it with `mvn -pl metopsis-server -am verify -Dmetopsis.openapi.update=true` (a server test
fails until you do).

## Design notes (core)

- **Immutable command model.** `Input`/`Output` own their options because FFmpeg options apply to
  the *next* file. Commands render to an argument vector; nothing passes through a shell.
- **Overwrite is explicit** (`-y`/`-n`): without it FFmpeg prompts on stdin and hangs.
- **Filtergraph escaping** applies FFmpeg's two in-process levels automatically; expressions like
  `min(1280,iw)` need no manual quoting.
- **Progress** comes from `-progress pipe:1` (key/value blocks), not from scraping stderr.
- **Stopping** escalates `q` on stdin (FFmpeg finalizes the file) → SIGTERM → kill of the process
  tree, each after the grace period. `close()` on an `Execution` guarantees no orphaned FFmpeg; a
  lazily installed shutdown hook covers JVM exit.
- **Interrupts propagate**: interrupting a thread blocked in `await()`/`run()` stops FFmpeg first.
- **Listeners can't stall FFmpeg**: streams are drained on virtual threads and listener exceptions
  are contained.
- **Sealed results** (`Succeeded | Failed | Cancelled | TimedOut`) and sealed probe streams
  (`VideoStream | AudioStream | SubtitleStream | OtherStream`) make handling exhaustive.

## Logging

Library modules use the **SLF4J 2 API** only; applications choose the backend (Logback in the
examples, Spring Boot's default in the server). Loggers:

- `com.metopsis.*`: lifecycle (start, stop escalation, exit) at DEBUG/INFO/WARN.
- `com.metopsis.ffmpeg`: FFmpeg's own stderr, one level below FFmpeg's severity (error → WARN,
  warning → INFO, info → DEBUG). Failures are reported through `ExecutionResult`; FFmpeg logs
  recoverable decode glitches at error level.
- `com.metopsis.jobs.engine` and `com.metopsis.jobs.task.ffmpeg`: the job engine's lifecycle lines
  and the FFmpeg command of a job. Job logs can be kept per job (see the PostgreSQL section).

## Building

Requires JDK 25+ and Maven 3.9+.

```bash
mvn verify                                       # unit + integration tests (needs ffmpeg)
mvn verify -pl '!metopsis-it'                    # without FFmpeg
mvn verify -Dmetopsis.ffmpeg.home=/opt/ffmpeg-8  # test a specific FFmpeg build
mvn -Pformat spotless:apply                      # formatting is opt-in, see pom.xml
```

The build downloads its own Node and npm into `metopsis-ui/target` (versions pinned in the parent
POM), so no global Node is needed.

FFmpeg is located via `-Dmetopsis.ffmpeg.home`, `METOPSIS_FFMPEG_HOME`, then `PATH`; `ffmpeg` and
`ffprobe` must sit in the same directory so both come from one installation.

## Dependency policy

| Library | Where | Why |
|---|---|---|
| SLF4J API | all library modules | logging facade |
| Logback | examples, server, CLI (runtime) | logging backend |
| commons-io | `metopsis-library` (planned) | polling folder monitor (works on NFS/SMB where `WatchService` misses events); not added until library scanning is |
| SnakeYAML Engine | `metopsis-jobs-spec` | YAML 1.2 safe loading; also reads JSON (payload codec). Keeps the module free of any Jackson major version |
| PostgreSQL JDBC driver | `metopsis-jobs-postgres` (server runtime) | the persistent, multi-worker job store: `SELECT ... FOR UPDATE SKIP LOCKED` claiming and `LISTEN`/`NOTIFY` change feed (`PGConnection`). Version pinned to what Spring Boot manages |
| Spring Boot JDBC (`spring-boot-starter-jdbc`, HikariCP) | starter (optional), server | the `DataSource` the PostgreSQL store runs on, pooled by HikariCP (Boot's default) |
| Testcontainers (PostgreSQL, JUnit) | `metopsis-jobs-postgres`, starter, `metopsis-it` tests (server too) | runs the store contract, the change feed and the integration tests against a real `postgres:18-alpine`; tests skip when Docker is missing |
| Flyway (core, PostgreSQL) | starter, server; `metopsis-jobs-postgres` tests | applies the store's migrations (own history table `metopsis_schema_history`); kept out of the JPMS library because it brings Jackson 2 |
| picocli | `metopsis-cli` | command-line parsing, help, completion |
| Jackson 3 (databind) | `metopsis-client` | reads and writes the API records exactly as the server (Spring Boot 4, Jackson 3) does: records and `java.time` built in. Kept out of `metopsis-api`, which stays dependency-free |
| Spring Boot 4 (web MVC, actuator, validation) | starter, server | the server runtime: virtual-thread MVC (SSE without a reactive stack), configuration binding, health, graceful shutdown |
| Spring Security OAuth2 resource server | server | optional `oidc` profile: JWT validation against any OIDC issuer (Keycloak) |
| springdoc-openapi (webmvc-api) | server | OpenAPI document generated from the controllers; source of the UI's TypeScript types. No Swagger UI bundled |
| Micrometer | starter (optional) | pool and job-event metrics when Actuator is present |
| jakarta.validation | server | REST DTOs and Spring config properties. Job files use path-precise structural validation instead, which reports better errors than bean validation for nested YAML |
| frontend-maven-plugin (+ Node, npm) | `metopsis-ui` build | runs the UI build and tests inside `mvn verify` with a pinned, downloaded Node: one command builds everything, the same on every machine |
| React, react-router | `metopsis-ui` | the UI framework and client-side routing |
| shadcn/ui (Radix UI, Tailwind CSS, lucide icons, sonner) | `metopsis-ui` | the component kit: accessible primitives, copied into the source rather than a dependency on a component library's release cycle |
| Zustand | `metopsis-ui` | the one jobs store patched by events (decided with the user); tiny, no providers |
| @microsoft/fetch-event-source | `metopsis-ui` | SSE over `fetch`, so the bearer token can be sent (`EventSource` cannot set headers; decided with the user) |
| openapi-typescript, openapi-fetch | `metopsis-ui` | API types generated from the server's OpenAPI document and a typed fetch client: no hand-written DTO types to drift |
| oidc-client-ts | `metopsis-ui` | OIDC authorization code + PKCE with refresh, for the `oidc` profile |
| TanStack Table, TanStack Virtual | `metopsis-ui` | the jobs table (selection) with a virtualized body for thousands of rows |
| react-day-picker | `metopsis-ui` | the calendar of shadcn's Calendar, in the date-and-time picker for scheduled starts |
| @xyflow/react | `metopsis-ui` | the graphs (builder pipeline, jobs board, dry-run plan, a job's batch); shadcn has none |
| CodeMirror 6 (view, state, language, lang-yaml, lint, autocomplete, commands, search, @lezer/highlight), codemirror-json-schema | `metopsis-ui` | the YAML editor with completion and lint from the job-file JSON Schema, themed from the shadcn tokens; shadcn has none. The extensions are listed one by one instead of `basicSetup`, so the editor has exactly the keymaps and gutters it shows |
| Recharts | `metopsis-ui` | charts, through shadcn's chart component |
| yaml (eemeli/yaml) | `metopsis-ui` | the job builder edits the YAML document in place, keeping comments, order and quoting: forms and text edit one source |
| zundo | `metopsis-ui` | undo/redo for the builder's Zustand store (the text only) |
| cmdk, react-resizable-panels | `metopsis-ui` | shadcn's command palette and resizable panes are built on them |
| Geist, Geist Mono (@fontsource-variable) | `metopsis-ui` | the UI typeface, bundled: no font CDN |
| Vite, TypeScript, Vitest (jsdom) | `metopsis-ui` build | bundling, type checking, tests |
| Lombok | — | not used: records cover it, and it tracks javac internals, which is fragile on an early-access JDK |
