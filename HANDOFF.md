# Metopsis — Handoff

Snapshot: 2026-12-09. The codebase was restructured into four modules (core, engine, cli, server)
with a single-process engine; see §4 for the decisions. This file is the source of truth for
**status, decisions and next steps**; `CLAUDE.md` holds the working rules. Update both when things
change.

---

## 1. What this project is

A from-scratch rewrite of *metopsis* (Rogeert's Java FFmpeg media library) that:

- replaces the **Jaffree** dependency with its own FFmpeg CLI wrapper (`metopsis-core`);
- adds media recipes (ladders, hardware profiles, HLS/CMAF packaging, stream extraction);
- adds a **job engine** that runs jobs in one process and hands every change to listeners, so an
  application keeps whatever history it wants;
- adds **YAML job files** and a **CLI**;
- adds a **Spring Boot server** (REST + SSE, optional OIDC) with a **React + shadcn/ui** UI bundled
  in the jar.

The original metopsis code (Lombok `@SuperBuilder`, polling scheduler, Jaffree) was studied and
deliberately **not** ported; see §5 for why.

---

## 2. Module status

| Module | Status | Notes |
|---|---|---|
| `metopsis-bom` | done | Lists core and engine. Parentless on purpose (no third-party version leakage) |
| `metopsis-core` | done | Only dependency: SLF4J API. Packages: `command`, `filter`, `execution`, `probe` (the FFmpeg/FFprobe wrapper); `hls` (master/media playlist model, RFC 8216 writer, strict master parser + `MasterUpdate`; media playlists are only summed, not modelled); `media` (ladders, codec levels, hardware profiles, HLS plans, `HlsPackager`, `StreamExtraction`; AES-128 segment encryption: `SegmentEncryptor`, `ContentKeys`, `HlsEncryption`). Test-jar with `TestMedia` and `TestStreams` |
| `metopsis-engine` | done | `JobEngine` (single process, builder API, listeners), tasks (FFmpeg, write-file, write-master, update-master, write-key, encrypt-segments), `HlsJobs` (plan → graph), job files (`jobfile`: parser, compiler, JSON Schema), `JsonPayloadCodec` (`json`) |
| `metopsis-cli` | done | `run`, `validate`, `probe` on a local engine. Shaded `metopsis.jar` |
| `metopsis-server` | done | Spring Boot 4.2 app: REST + SSE + OpenAPI, optional `oidc` profile, engine from `metopsis.engine.*`, health and metrics, sources and library layout (`server.library`: `NameParser`, `LayoutTemplate`, `MediaRoots`; scanning todo), playback (`server.playback`: signed master links for the nginx of `deploy/hls-nginx`, and a self-check of its protection), and the UI (`src/main/ui`: React 19 + Vite + TS + shadcn/ui + Zustand, built by `frontend-maven-plugin` into the jar's `static/`). `-exec` jar |

Removed on 2026-12-09 (§4): `metopsis-jobs-postgres` (the PostgreSQL store and job history),
`metopsis-client` and the CLI's client mode, `metopsis-examples`; `metopsis-hls`, `metopsis-media`,
`metopsis-jobs-spec`, `metopsis-api`, `metopsis-spring-boot-starter`, `metopsis-library`,
`metopsis-ui` and `metopsis-it` were merged into the four modules.

Test counts (2026-12-10, after secure HLS and the stepped builder; `mvn -B -o clean verify` green
on JDK 25, FFmpeg 8.0, Docker): core 141 (4 skipped on Windows, see §3) + 15 integration, engine
505 + 7 integration (`JobsIT`, `TrackJobsIT`, `ExtractIT`), server 97 (1 skipped on Windows:
symbolic links need a privilege) + 5 integration (`ServerIT`, `OidcUiIT`, `NginxPlaybackIT`),
cli 10, ui 130 (Vitest, run by `mvn verify`).

---

## 3. Verification status — READ THIS FIRST

Phases 0–5 were written in browser sessions (JDK 21, FFmpeg 6.1, no Maven Central). On
**2026-12-06** the project moved to a local Windows 11 machine and **`mvn verify` ran green** with
**JDK 28-ea+27**, Maven 3.9.11 and **FFmpeg 8.0** (gyan.dev essentials build via Chocolatey).

**Verified locally (2026-12-06):**
- All parent-POM plugin/dependency versions resolve from Maven Central as written.
- JDK 28 EA: compiles with `-Xlint:all -Werror`; JPMS + Surefire patching worked (JPMS was dropped on 2026-12-09).
- **JDK 25 (Corretto 25.0.1), after the switch to release 25:** full `mvn verify` green, 149 tests.
  javac 25 reported a `classfile` lint warning that javac 28 EA did not (Boot's `Health` carries
  `@JsonInclude`; the starter now has `jackson-annotations` as `provided`). This was also the
  IntelliJ "warnings found and -Werror specified" failure.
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

**Phase 6 verified (2026-12-06):** Spring Boot 4.2 runs on JDK 28 EA; the `-exec` jar starts
(health UP, pools, OpenAPI). `ServerIT` drives the real server over HTTP. The `oidc` profile is
tested with a stub `JwtDecoder` only: **never run against a real Keycloak**.

**Phase 8 verified (2026-12-06):** `mvn clean verify` builds the UI with the downloaded Node
v24.23.0 and runs its Vitest suite (store merge by version, the SSE reconnect loop with fresh
token and `Last-Event-ID`, snapshot retry, reset recovery, return-path guard). Over real HTTP the
server serves the page, hashed assets (`immutable`) and client-route deep links (`no-cache`), also
under `oidc` (`OidcUiIT`). **Never opened in a browser**: layout, dark mode, the virtualized table,
the xyflow graph and the CodeMirror editor were type-checked and bundled, not looked at. **OIDC
login (PKCE, refresh, logout) never ran against a real Keycloak.**

**Track jobs and graphs verified (2026-12-06):** `TrackJobsIT` with FFmpeg 8 adds an AC-3 dub
(re-encoded to AAC) and an `.srt` to a package **at the same time** and reads the merged master
back (both renditions kept under the lock, the dub default, subtitles not default, the subtitle
playlist timed to the package); a collision with the package's Italian track and a track job not
waiting for its package are refused with exact messages; an audio-only package plays from its
master in ffprobe. The UI was looked at in headless Chrome (CDP) against the real server: builder
pipeline graph, track form, audio-only form, review with the dry-run plan graph, the jobs board
while a batch ran (live progress) and after, light and dark. That run found the race the server now
refuses: a subtitle job without `dependsOn` on its package's job failed its master merge (no master
yet). Not looked at: phone widths, dragging a connection in the pipeline graph (covered by unit
tests of the action, not by a browser drag). **Not verified in a player:** a track added to a
package whose segments differ from it (an fMP4 dub added to an MPEG-TS package, or the reverse):
the merge does not check that `segmentFormat` matches the package's, and players are not known to
switch between the two within one presentation. Pass the package's `segmentFormat` until that is
checked or refused.

**Sources and the library verified (2026-12-07):** `ExtractIT` with FFmpeg 8 extracts from one
multi-track MKV an AC-3 track (copied), an AAC track re-encoded (`codec: aac`, language tag kept),
SubRip converted to WebVTT and the H.264 video copied to MP4, and refuses a copy into the wrong
container at compile time with the fix. `LibraryApiTest` runs the endpoints against a real file:
browse confined to the root (`..` → 403), probe with streams and the guessed episode, 422 for a
non-media file, placement with the server's and a job's templates, the package's existing tracks,
and template mistakes with field and position. In headless Chrome against the real server (light,
dark, 390 px phone): browsing, the inspector, a 6-job batch from one episode (video package, two
Italian tracks, two subtitle tracks, one extracted file) submitted and run to the end (11 jobs
succeeded), a second batch adding tracks named apart from the package on disk (`it-3`), a movie
with a job-specific template, a template typo shown at its field. Found and fixed there: quick
successive stream toggles dropped earlier ones (stale state; now functional updates, tested).
The review then found, and FFmpeg 8.0 confirmed, that **`.mks` has no muxer FFmpeg picks by
itself** and that `.m4a` (the `ipod` muxer) takes only AAC, ALAC and AC-3, `.mov` no Opus/FLAC,
`.m4v` no HEVC: every extract now passes `-f <muxer>`, the copy table is the measured one, HEVC
into MP4/MOV is tagged `hvc1`, and `ExtractIT` runs `.mks`, `.ass`, AC-3 and AAC into `.m4a`.
Also fixed: "Other folder" assumed no package was there (an audio-only `hls` job could have
replaced an existing master; the server now inspects the folder), a batch could be made for the
title before an edit (a placement now belongs to the request it answered), re-packaging over a
package now replaces its tracks' folders (`replace: true`) instead of being refused, extracted
files are named apart from the title's existing ones, a default audio track is always chosen for a
new package, `${` in paths is escaped, a root's own folder is no longer read as a show's name,
only media files are probed (a playlist could make FFprobe open files outside the root), and an
invalid path is a 404, not a 500.
Not looked at: image subtitles (FFmpeg cannot make PGS for a fixture; covered by unit tests),
a root with thousands of entries, network shares. **The link-escape test of `MediaRoots` skips on
Windows** (creating a symbolic link needs a privilege): a link leading out of a root has not been
refused in a real run yet; the check is on `toRealPath`, which should hold on Linux.

**Package picks verified (2026-12-07):** `TrackJobsIT.aPackageTakesOnlyThePickedTracks` packages, in
one `hls` job, the video, the second audio track and the subtitles of a multi-track MKV, and the
master lists exactly those (the first audio track is left out). In headless Chrome: the package
card (one video radio, audio and subtitle checkboxes, image subtitles disabled, One job / A job per
track), both modes' batches (1 job vs 4), a one-job batch run to the end, and the board with one
batch filling the page. Not looked at: the board with many batches at once (each scrolls, sized to
its rows up to 720 px).

**Restructure verified (2026-12-09):** after each step `mvn -B -o clean verify` ran green with
FFmpeg 8.0 (integration tests run, not skipped). The tests that assert exact FFmpeg commands,
filtergraphs and playlists were moved unchanged and pass unchanged, so the command lines did not
change. The engine's dependency + cancel stress test passed 300 repetitions per run. New tests
cover what the split extracted: the engine's RAM limit, listener order, a slow listener, `close()`
marking unfinished jobs FAILED; `AttributeList`, `RenditionNames`, `Container`, `TrackSelector`,
`HardwareProfile` (every profile's exact encoder options), `HlsRequest`'s builder; the job-file
compiler (a fake prober, no FFmpeg).

**Review of the restructure (2026-12-09, `metopsis-reviewer`), fixed with tests:**
- A zero-backoff retry starts its next attempt before the previous runner settles; `settle` now
  removes only its own runner (`running.remove(id, runner)`), so a cancel during attempt 2 still
  reaches it (`cancelReachesTheSecondAttemptOfAZeroBackoffRetry`, ×100).
- `cancel` returned true for an attempt whose outcome was already decided; the runner now refuses
  a stop once `outcome()` has run, and `cancel` returns false.
- `submit` racing `close()` could add a job after the shutdown sweep; a read/write `lifecycle` lock
  now orders them (`submitRacingCloseNeverLeavesAnUnfinishedJob`, ×50).
- `close()` on an interrupted thread skipped its waits; it now clears the flag, finishes the
  sweep and restores the flag.
- Deliberate behaviour change: a track's `name:` now goes through `RenditionNames.folder` like
  language folders, so `name: con` writes `audio/con_` (Windows device names are never folders).
  Earlier it was used verbatim. Names were and are limited to letters, digits, `-` and `_`.
- Left as is: `write-master` renders the playlist at run time, not at plan time (a model bug would
  surface when the step runs, not at submit); the media-duration parser accepts slightly more
  formats than before.

**PostgreSQL store (2026-12-09, removed the same day):** it was verified against a container, then
removed with the restructure (§4). Its history is in git (`973fc97`).

**Secure HLS verified (2026-12-10):** FFmpeg 8.0 refuses `-hls_key_info_file` with fMP4
("Encrypted fmp4 not yet supported"; with MPEG-TS it works but uses one IV for every segment), so
Metopsis encrypts the segments itself after the encode (§4). `PackagingIT` decrypts an encrypted
package with `javax.crypto` and decodes it with FFmpeg through a local copy of the key
(`-allowed_extensions ALL`); no segment of it is plain fMP4. The njs module ran on nginx
1.29.8-alpine (njs 0.9.6, QuickJS engine) and agrees byte for byte with `PlaybackTokens` on the
shared vectors (`deploy/hls-nginx/test-vectors.json`, checked by `test/selftest.js` and
`PlaybackTokensTest`). Against the compose container, by hand with curl: master, media playlist,
init, segment (with a byte range: 206) and key served (bytes equal to the disk, the key `no-store`);
a flipped character, another content id, a token used as another type, an expired token, the lock
file, `..` and plain or internal paths refused (403/404); POST 405; an unknown origin gets no CORS
header. `NginxPlaybackIT` (skips without Docker) runs the same through the server: it packages an
encrypted clip through `POST /api/jobs`, passes all 13 rows of `/api/playback/checks`, and FFmpeg
decodes a link the server made, over HTTP. In Chrome (headless, server on 8091, nginx on 8088):
hls.js plays the encrypted package (the key is fetched once per media playlist), the network shows
only `/movie/<id>/<type>/<token>` URLs, all checks pass, and an hls job's **Play** button opens
its package; light, dark, 390 px.
FFmpeg as an HLS client refuses the extensionless segment URLs unless given `-extension_picky 0`
(players do not care). Reading a multi-variant master, FFmpeg logs NAL/packet-corrupt warnings at
the start: the same happens with a clear package read from disk, so it is FFmpeg's, not the
encryption's.

**Still unverified:**
1. **`ProcessExecutionTest` (4 tests) is skipped on Windows**: it needs `/bin/sh`. The `q` → SIGTERM →
   tree-kill escalation with a process that ignores `q` has therefore only run on Linux (in the
   sandbox). On Windows there is no SIGTERM (`destroy()` = `TerminateProcess`). The cancel path is
   covered by `JobsIT`, but not the escalation stages one by one. Run on Linux CI or port the test.
2. **Hardware profiles** (VAAPI, QSV, VideoToolbox, NVENC HEVC/AV1) and **libsvtav1**: option names
   come from FFmpeg documentation as remembered. Verified: CPU + H.264, and **NVENC + H.264**
   (2026-12-06, RTX 4070 Ti, driver 621.40, Windows, FFmpeg 8): the zero-copy path (`-hwaccel cuda
   -hwaccel_output_format cuda`, HEVC 1080p source, `scale_cuda`, `h264_nvenc` p5/hq/vbr) ran
   single-pass HLS with two audio tracks at ~25x real time; segments probe as H.264 High 1280x690.
   Seen there: when a job is stopped (timeout), the CLI progress line jumps to 100% before the
   failure; cosmetic, not fixed.
3. **HDR tone mapping** (zscale/tonemap) was never executed.
4. **Linux/macOS with FFmpeg 8**: the local machine is Windows; the GitLab CI (Linux) has not run.
5. Plugin/dependency versions resolve, but nobody checked for newer ones
   (`mvn versions:display-dependency-updates versions:display-plugin-updates`).
6. Seen in the restructure's browser check (2026-12-09), older than it, not fixed: at 390 px the
   job-detail title and id are clipped on the left; and a job file whose `vars:` uses
   `${env:HOME}` is refused by the server even when `?var=` overrides that variable.
7. **Secure HLS in other players**: Safari/AVPlayer (native AES-128 with fMP4), ExoPlayer and smart
   TVs were not tried (no macOS or devices here); only hls.js in Chrome and FFmpeg. TLS in front of
   nginx, and a CDN in front of it, were not set up (README: per-session URLs defeat shared CDN
   caching of segments unless the edge checks the token itself).
8. **Secure HLS on a Linux host**: keys are `rw-r-----` and nginx reads them through the key
   store's group (setgid folder, gid 101; `deploy/hls-nginx/README.md`). Only Docker Desktop on
   Windows was tried, which ignores POSIX modes on bind mounts. Also untried: a library folder
   whose name has a `?` (impossible on NTFS); such packages are refused on purpose, since nginx
   splits an internal redirect at `?`.

CLI symbols (`✓ ✗ → …`) fall back to ASCII (`OK FAIL -> ...`) when the output charset cannot
encode them (legacy Windows code pages, pipes on Windows): `Glyphs` in the CLI.

---

## 4. Decisions (made with the user; don't silently change)

| Topic | Decision |
|---|---|
| Modules and engine | **Four modules** (decided 2026-12-09, plan approved by the user): core (FFmpeg, HLS and media as packages), engine (single process), cli (local only), server (with the UI). Supersedes the rows on job topology, the job store, retention, the change feed, migrations, job logs and the CLI's client mode below, which are kept struck through for history |
| Engine persistence | **Jobs in RAM**, a configurable cap on finished jobs (`maxFinishedJobs`, 1000 by default); integrators persist through `JobListener` (`onEvent`, `onLog`). **No restore** after a restart: a half-run FFmpeg job cannot be resumed. On `close()` every unfinished job is marked FAILED, "engine stopped before the job finished", and listeners get those events before it returns; after a crash the integrator marks its stale QUEUED/RUNNING rows failed at startup (README) |
| JPMS | **Dropped** (decided 2026-12-09): no `module-info`; `-Xlint:all -Werror` stays |
| Spring | Where Spring is used, the server uses what Spring provides (`@ConfigurationProperties`, actuator health, Micrometer); plain `@Configuration`, no auto-configuration module |
| Java | **JDK 25 (LTS)** target, changed from JDK 28 EA on 2026-12-06: GA builds, IDE/formatter/CI support. The code used nothing newer than 25. `StructuredTaskScope` (final in 28) stays a later option. No `--enable-preview` |
| FFmpeg integration | **CLI process wrapper** (`ProcessBuilder`), not FFM/JavaCPP bindings |
| Jaffree scope | Replicate what it does but with a better design: file/URL I/O, filtergraphs, progress, ffprobe, capabilities. **Still todo**: stdin/stdout pipe adapters and frame-level (NUT) I/O; see §7 |
| ~~Job topology~~ | ~~**Abstract**: one engine works in-memory, persistent, or distributed via the `JobStore` SPI~~ (superseded 2026-12-09: single process) |
| HLS encoding | **Configurable**: `SINGLE_PASS` (default, decode once + split) or `PER_RENDITION` |
| HLS output layout | **The original metopsis layout** (decided 2026-12-06): `master.m3u8`, `video/<rung>/` (`720p`), `audio/<ISO 639-1>/` (`it`; a second `it` → `it-2`), `sub/<ISO 639-1>[-forced]/`, each with `playlist.m3u8`, `init.mp4`, `segment_00000.m4s` (subtitles: `it.vtt`; MPEG-TS: `segment_00000.ts`, no init). Video folders take the ladder rung's name (a 1280x536 scope film is still `720p`); a smaller native top rung is named by its height in the box's shape (1600x900 and 1600x668 → `900p`), so names follow quality. Folder names are unique ignoring case; tracks with no language (or `und`/`zxx`/`mis`/`mul`) are numbered. The library tree (`movies/<Title (Year)>/`, `shows/<Show>/s01/e03/`) and `master_streaming.m3u8` (HMAC) belong to the server's library; the `hls` task writes into the output it is given |
| Library scanning / HMAC playlists | In the server's `library` package (was its own module until 2026-12-09); never in core or engine |
| Sources and library layout | Decided 2026-12-07, asked for by the user ("feed a movie, see what I can extract, run single jobs from it"; "show/season/episode/the-hls-folder"). **Extract to both**: a stream goes into the title's HLS package (track jobs) or to a standalone file (`extract` task). **Identity**: parsed from file and folder names, shown pre-filled and editable; no external lookup (TMDB rejected for now). **Templates**: server defaults in `application.yaml` (`metopsis.server.library`), overridable per job; the job file records the resolved paths. **Sources**: browsed only inside named roots (`metopsis.server.sources`). The package goes in a folder of the title's (`package-folder`, default `hls`): `shows/<Show>/s01/e03/hls/master.m3u8`, extracted files beside it (`Show - S01E03.it.srt`); this changes the row above, where the title folder was the package |
| Dependencies allowed | commons-io (server library), Lombok *if it makes sense* (decided **no**: records cover it, and it breaks on EA JDKs), jakarta.validation *where it makes sense* (server REST/config only) |
| Logging | **SLF4J 2 API** in libraries; Logback only in runnables (CLI, server via Boot) |
| YAML | **SnakeYAML Engine** (YAML 1.2, safe loader), not Jackson. Keeps the engine free of Jackson 2/3; the server uses Jackson 3 via Spring Boot 4 |
| CLI | picocli; **local only** (2026-12-09): `run`, `validate`, `probe`. The client mode (done 2026-12-06) was removed with `metopsis-client` |
| UI | React + shadcn/ui (shadcn components first, custom only where shadcn has none), **bundled in the Spring Boot jar**. State management: **Zustand**; live updates through a **fetch-based SSE client** (`@microsoft/fetch-event-source`), so the bearer token can be sent under `oidc` (both decided 2026-12-06) |
| Live updates | **SSE** (server→browser), commands via REST |
| Auth | **Pluggable, off by default**; optional OIDC resource-server profile (Keycloak works), roles `viewer` / `operator` |
| Network binding | The server listens on **all interfaces** by default, with or without `oidc` (decided 2026-12-06, localhost-only rejected). Without `oidc` it is meant for a trusted network: anyone who reaches it can run arbitrary FFmpeg jobs as the server user |
| ~~JPMS + Spring~~ | ~~Libraries are JPMS modules; the starter and server run on the classpath~~ (superseded 2026-12-09: no JPMS anywhere) |
| Config files | Spring config is **YAML only** (`application.yaml`, `application-<profile>.yaml`); no `.properties` |
| Version info | The CLI reads its version from the jar manifest (`Implementation-Version`), no filtered resource |
| ~~Job store~~ | ~~**PostgreSQL only**~~ (superseded 2026-12-09: no store; listeners) |
| ~~Job retention~~ | ~~30 days by default, in both stores~~ (superseded 2026-12-09: `maxFinishedJobs`) |
| ~~Change feed~~ | ~~Coalescing~~ (superseded 2026-12-09: the engine publishes every change, in order, per listener) |
| ~~Schema migrations~~ | ~~The starter runs Flyway~~ (superseded 2026-12-09: no database) |
| Job list order | **`createdAt` descending, then `id` descending** (decided 2026-12-09, user approved the plan). Paging uses `GET /api/jobs?before=<jobId>`; an unknown or purged cursor is a 400 |
| Job logs | Each job keeps its last `logLinesPerJob` lines (500) in memory; listeners receive every line through `onLog` and may store them (2026-12-09; the persisted, filtered log store went with PostgreSQL) |
| HLS delivery security | Decided 2026-12-09/10 with the user. **Signed URLs + AES-128**, no DRM. **No file or folder name in any URL**: `/<prefix>/<contentId>/<master\|playlist\|init\|segment\|key>/<token>`; the content id is the caller's (the UI defaults it to a 6-digit hash of the path), the prefix comes from the library kind (`movie`, `episode`, else `metopsis.server.playback.default-prefix`, `v`). Tokens are **opaque**: AES-256-GCM over expiry, optional client IP and the path, bound to the URL by the associated data (chosen over HMAC-signed paths, which would show the path) |
| HLS delivery server | **nginx validates and rewrites by itself** (njs, stateless; image `nginx:1.29.8-alpine`, `js_engine qjs`), `deploy/hls-nginx` (docker compose). Metopsis signs only the master link and is never on the streaming path; nginx signs everything below it, with the master's expiry and IP. Revocation: short lifetimes or a new token key |
| fMP4 encryption | **Metopsis encrypts** (user's choice, 2026-12-10), because FFmpeg 8 cannot encrypt fMP4 HLS: encodes write into `.clear/`, an `encrypt-segments` step encrypts whole segments (AES-128-CBC, IV = media sequence number) and writes the playlists; init segments and WebVTT stay clear |
| Keys and secrets | Content keys: 16 random bytes per package in a **key store outside the media root**, made by a `write-key` step at run time; playlists say `metopsis-key:<kid>`. The key store is given to the job-file compiler (`metopsis.server.playback.key-store`, CLI `--key-store`), not a job-file field. The token key comes **only from the environment** (`METOPSIS_PLAYBACK_TOKEN_KEY` for the server, `HLS_TOKEN_KEY` for nginx: the same 32 bytes) |
| Player | **hls.js** in the UI (Playback page) |
| Track jobs | **Both** (decided 2026-12-06): `hls-audio` / `hls-subtitles` tasks **add** tracks to an existing package (they write `audio/<name>/` or `sub/<name>/` and update `master.m3u8` in place, parsed strictly and merged under a lock), and `hls` takes `video: false` for audio-only packages. Asked for by the user: "create jobs of only adding one source of audio" |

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

**Media** (`core.media`)
- Planning is **pure** (no I/O): `HlsPlanner.plan(probe, request)` → `HlsPlan` (steps DAG).
- Ladders **never upscale**, respect display aspect (SAR), dedupe sizes keeping the smaller box's
  budget, scale bitrate by area used (floor 0.5) and codec factor (HEVC 0.6, AV1 0.5).
- Codec levels come from the H.264/HEVC/AV1 level tables; `CODECS` strings must be exact.
- A `HardwareProfile` owns decode flags, frame memory, scaler, deinterlacer and encoder together.
  Zero-copy pipelines must never get `-pix_fmt` or CPU filters.
- Both strategies produce **identical output** (layout and byte-identical `master.m3u8`). The master
  playlist is written from the plan, not by FFmpeg. Key frames forced on segment boundaries.
- Layout (§4): `master.m3u8`, `video/<rung>/` (`720p`), `audio/<ISO 639-1>/` (`it`; a second `it` → `it-2`),
  `sub/<ISO 639-1>[-forced]/`, each with `playlist.m3u8`, `init.mp4`, `segment_00000.m4s`
  (subtitles: `it.vtt`; MPEG-TS: `segment_00000.ts`, no init).
  Every rendition is **its own HLS output**, also in single pass (one process, one decode, a
  `split`, N outputs): no `-var_stream_map`, which would rename the init to `init_N.mp4` and fails
  with an absolute `%v` init path (FFmpeg 8).

**Engine** (rules in `.claude/rules/engine.md`)
- Jobs are **data**: a `TaskPayload` record + a `TaskHandler` resolved by type. No lambdas in jobs.
- `Job` is an immutable snapshot; transitions validate the current status and bump `version`.
- `JobTable` is the only mutable job state, behind one `ReentrantLock`. It publishes each event in
  the same step as the change, so every listener sees a job's changes in order; `whenDone` waiters
  complete outside the lock.
- `EventPublisher`: one queue and one virtual thread per listener; a slow listener delays only
  itself, a throwing one is logged. `close()` drains the queues.
- Eviction: beyond `maxFinishedJobs` the oldest finished jobs go, never one an unfinished job
  depends on. A missing dependency skips its dependent.
- `ReadyQueue`: the best job by effective priority (aging; ties by queue time); `notBefore` with a
  timed wait on one `Condition`. No polling. Only the dispatcher acquires pool permits; `settle`
  releases the permit before recording the outcome.
- `JobRunner`: one virtual thread per attempt and a timeout watchdog; stops by interrupt with a
  `StopReason` (cancel, timeout, shutdown). Cancel and start are atomic under `launchLock`. Once
  the attempt's outcome is decided the runner refuses a stop (`cancel` returns false); `settle`
  removes only its own runner, since a zero-backoff retry may already have started the next one.
- `submit` holds the `lifecycle` read lock, `close()` its write lock while it flips `stopping`: no
  job is added after the shutdown sweep. `close()` keeps the caller's interrupt flag but does not
  let it cut the sweep short.
- `close()`: stop accepting, wait `shutdownGrace` for running jobs, interrupt the rest; every
  unfinished job becomes FAILED ("engine stopped before the job finished") and its event is
  delivered before `close()` returns. Nothing is retried after a stop.
- Log lines are numbered 1..n per job (`LogTails`); each job keeps the last `logLinesPerJob`.
- Pools are semaphores. `video` steps go to the pool named after the hardware profile.

**Job files** (`engine.jobfile`)
- Strict keys ("did you mean"), all problems reported at once with exact paths.
- `hls` inputs are **probed at compile time** (they must exist then).
- In YAML flow style (`{…}`, `[…]`), values containing `${…}` must be quoted; the parser hints at it.
- One `TaskReader` and one `TaskCompiler` per task type; the YAML format and its messages are a
  contract with users' files and the UI builder.

**Server**
- **FFmpeg fail-fast**: the application context does not start without FFmpeg; health is DOWN
  when FFmpeg is older than 8 or the engine is not running.
- Job files submitted over HTTP **cannot read the server's environment** (`${env:…}` is
  "not defined"); variables come from `?var=name=value`. Relative paths resolve against
  `metopsis.server.jobs-directory`; raw `ffmpeg` tasks run with that as working directory
  (`FFmpegTask.workingDirectory`).
- SSE ids are `<instance>-<sequence>`. Every stream starts with `connected` (its resume position);
  a resume replays exactly the missed events, or sends `reset` when they are gone (buffer overrun,
  other instance, backlog larger than the subscriber queue — replaying that would overflow and
  loop). Publishing never blocks the engine: a full subscriber queue ends that stream, and the
  client resumes.
- Open streams end **when shutdown starts** (`ContextClosedEvent`), not at bean destruction: the
  graceful web-server shutdown would otherwise wait the full grace period on them (`ServerIT`).
- Errors are RFC 9457 problem details; job-file problems carry `problems[{path, message}]`.
- `openapi.json` is generated by `OpenApiContractTest` into `metopsis-server/target/openapi/`,
  and the committed copy `metopsis-server/src/main/ui/src/api/openapi.json` is **the contract**: the test fails when
  they differ (refresh with `-Dmetopsis.openapi.update=true`). Every API record component is
  `required`; the ones marked `com.metopsis.server.api.view.Nullable` are also nullable, so the generated TS
  types say `T | null` exactly where it is true.

**Track jobs** (`hls-audio`, `hls-subtitles`; `MasterMode.MERGE`):
- The existing master is read by `PlaylistParser.parseMaster`, which **refuses** what it does not
  model (I-FRAME streams, CLOSED-CAPTIONS, unknown attributes) with the line number: rewriting
  would silently drop it. Never make it lenient without modelling the tag.
- **Every** write of a `master.m3u8` takes one lock (`MasterPlaylistFiles`): merges
  (`update`, the `update-master` task) and the master an `hls` job writes (`replace`, the
  `write-master` task, also used by `HlsPackager`). The lock is an in-JVM `ReentrantLock` keyed by
  the folder's real path plus an OS file lock on `.master.m3u8.lock` (left in place); the write
  goes to a temp file, then an atomic move. A package rewritten while a track is merged can no
  longer lose the merge or its new ladder. Never write a master with a plain `write-file` task.
- A master is extended only when all its variants reference **one** group of the added type (or
  none does): `MasterUpdate.requireMergeable`, checked at compile time against the master on disk
  and again in the merge. Several groups (an AAC and an EC-3 ladder) are refused, not collapsed.
- Track folders (`audio/<name>`, `sub/<name>`) and rendition URIs compare **ignoring case**, on
  every OS: `audio/IT` and `audio/it` are one folder on Windows and macOS, and a package must stay
  portable. The browser check does the same.
- A rendition with the same URI is **replaced**, so a rerun (at-least-once execution) is idempotent.
  New renditions join the group the variants already reference; codecs are added; bandwidth only
  when a variant had no group of that type; NAME is made unique in its group (" 2").
- Only AUDIO gets an automatic default (when its group has none); subtitles are default only when
  asked. A merged subtitle playlist is written at merge time with the package's duration (sum of
  the first variant's EXTINF), since an `.srt` has none.
- At compile time (`TrackFolderCheck`): a folder the package already has (on disk,
  or written by an `hls` job of the file) is refused unless `replace: true`; two track jobs of one
  file adding one folder are always refused; a track job that does not (transitively) depend on the
  `hls` job writing its package is refused. The browser checks mirror the last two where the
  folder is known from the text (`name:`).
- Exit key of every hls-type job is `<id>/master`, so `dependsOn` on a track job waits for its merge.

**Sources and library** (server `library` package, `LibraryService`):
- Every path a client sends for browsing or probing is relative to a named root and goes through
  `MediaRoots.resolve`: `..` and absolute paths are refused, and the real path (links followed)
  must stay under the root's real path. Listings leave out hidden entries and links leading out.
  (Job files themselves can still name any path: see §7.1a.)
- Templates are parsed when the server starts (a typo stops it, naming the setting) and when a
  job's own template is sent (400 with `field` and `position`). Values never add folders (`/`,
  `\`, `:` become `-`), characters Windows refuses are dropped, empty folders and `..` are
  refused, reserved names get `_`.
- Sources is a folder browser; a file opens the builder (`/submit?source=<absolute path>`),
  whose source panel makes jobs of the picked tracks: **one job** (`hls` with `video: { track }`
  when the source has several, `audio: { tracks }`, `subtitles: { tracks }`), **a job per track**
  (`hls` for the video, or the first audio track of an audio-only package, then
  `hls-audio`/`hls-subtitles` with `track:` and an explicit `name:` chosen apart from the
  package's existing tracks, case-insensitive, waiting for it), or **files** (`extract`,
  `stream:` its index). Adding to an existing package is always a job per track. (Decided with
  the user, 2026-12-07: everything from the input file, no guessing; Sources only browses.)
- The builder reads a job's input with `GET /api/sources:probe?file=` when it resolves (file
  vars and submit-time vars filled in) to an absolute path in a source folder; the server refuses
  any other path. Then tracks are picked from the file (the hls Tracks section, the track
  select of track jobs, the stream select of extracts) and the language filter is hidden.
- Track picks (`TrackPicks`) are 1-based positions among the source's streams of the kind (video:
  cover art skipped), taken in source order; picking audio by track and by language at once is
  refused, as is an image subtitle pick (no OCR). Without picks the planner chooses as before.
- Every compiled job carries `type` (the job file's task type) beside `job`: an `extract` runs as
  an FFmpeg task, and the UI tells them apart by this label.

**Scheduling and other batches** (asked for by the user, 2026-12-07):
- `JobSpec.startAt` becomes the job's `notBefore` when the job is ready (at creation without
  dependencies, at `queue()` with them); a retry's backoff never moves it earlier. `ReadyQueue`'s
  timed wait picks it up: no scheduler thread or polling loop.
- `after:` entries are resolved when the file is compiled (`JobRefResolver`; the server's is its
  engine) into external dependencies of the job's entry steps (`JobGraph.Node.external`), so the
  engine's usual rules apply: queued once they succeed, skipped if one fails or is cancelled.
  `{ group, job }` finds the newest job labelled `job` (or `<job>/master`) in that group.
  Without an engine (the CLI validating a file alone) every entry is a problem.
- `JobView.startAt` is the submitted start; the UI shows a queued job with a start ahead as
  "scheduled". Not done: recurring schedules (cron), and the pipeline graph does not draw
  dependencies on other batches.

**Secure HLS** (core `media.packaging`, engine tasks, `deploy/hls-nginx`, server `playback`):
- A content key is never on a command line, in a plan, payload, event, view or log line: steps
  carry the key's id and the key store, the bytes are made and read at run time only.
- An encrypted package never holds clear media outside `.clear/` work folders, which the
  encrypt step deletes; it is idempotent (a rerun finds the playlist already keyed, and a crash
  while deleting is finished by the rerun: `.clear` is first moved to `.clear-deleting` in one
  atomic move). Byte-range playlists are refused: whole-segment encryption pads every segment.
- A link bound to an address stores it the way nginx writes `$remote_addr` (dotted IPv4, IPv6 in
  RFC 5952 form), or it could never match.
- A track job on an encrypted package encrypts with the package's own key (from the master's
  `SESSION-KEY`); missing key file → a compile problem. Subtitles are never encrypted.
- No path in a URL: tokens are encrypted, not just signed, and bound to prefix, content id and
  type; every token below a master inherits its expiry and IP. nginx serves only paths that
  resolve inside `/media` (no scheme, no absolute path, no `..` escaping, no hidden segment) with
  the extension its type allows; anything it cannot rewrite makes the playlist a 403. Media and
  keys are reached only through `internal` locations.
- `PlaybackTokens` (Java) and `hls_secure.js` (njs) stay byte-identical: change both and
  regenerate `test-vectors.json`.
- The server logs a link's content id, package and expiry, never a token; the self-check's tokens
  live a minute and are never returned. Package paths from clients resolve inside the media root
  only, and "outside" answers like "missing" (404).

**UI** (`metopsis-server/src/main/ui`, rules in `.claude/rules/ui.md`):
- One jobs store (`src/store/jobs.ts`): a job replaces the known one only with a higher `version`.
  `src/live/liveJobs.ts` loads a snapshot (newest 1000 + every unfinished job) on the first
  `connected` and on `reset`, retries a failed snapshot with backoff, and after a reset re-reads
  jobs still shown unfinished that the snapshot no longer returns. Job events are merged in
  batches (100 ms).
- One event stream (`src/live/eventStream.ts`): the library's retry is off; the loop asks for a
  fresh token per connection, sends its own `Last-Event-ID`, backs off on errors and on
  connections that drop within 2 s of `connected`. 401 → sign in again; 403 → "No access".
- Client routes are listed twice: `App.tsx` and `UiConfiguration.ROUTES` (server forwards them to
  `index.html`). `index.html` is `no-cache`, `/assets/**` immutable for a year.
- Login (`oidc` profile only), **chosen during Phase 8, not yet confirmed with the user**: a public
  OIDC client with authorization code + PKCE (`oidc-client-ts`), tokens in the tab's
  `sessionStorage`, refresh tokens for renewal (one renewal in flight at a time), configured by
  `metopsis.server.ui.oidc.*` and published by the public `GET /api/ui-config`. The page, assets
  and ui-config are public under `oidc`; everything else keeps its role checks.
- `/callback` finishes the login with a full page load, because the event stream starts only on
  a normal page load.
- Graphs: every `@xyflow/react` graph goes through `components/graph/FlowCanvas` (base CSS only,
  colours from the tokens in `index.css`, zoom buttons, wheel scrolls the page) and the layered
  layout of `components/graph/layout.ts` (no layout library). The builder pipeline edits only
  through `actions.ts` (`addDependency` refuses cycles), like the forms.
- The job editor shows one step at a time (`model/steps.ts`: which steps a task type has, and
  `stepOf`, the step that owns a field path) under a row of step cards (`StepCards`), each saying
  what is picked in it (`model/summary.ts`, pure) and opening it. A problem opens the step of its
  field (`revealProblem`), and each card counts its errors, so a hidden step never hides an
  error. The step is view state in the store, not persisted. The pipeline graph shows only with
  two jobs or more (asked for by the user on 2026-12-10: the editor was "overwhelming").
- Track lists (the source card and the hls Source step) are one component,
  `features/sources/TrackList.tsx`: a count and All/None per kind; past 6 tracks a filter and a
  fixed-height scrolling list, so dozens of subtitles never take the page (user, 2026-12-10).
  While a source is open the builder shows it alone, not the draft's jobs under it. Its buttons
  say what they do to the draft: "Create N jobs" when the draft is empty or an untouched
  template, else "Add N jobs to the draft" or "Replace the draft" (Undo brings it back).
- The YAML editor has no CodeMirror theme: `theme="none"`, explicit extensions (no `basicSetup`),
  colours from `--code-*` and shadcn tokens. Form edits reach it as the smallest text change
  (`lib/minimalChange.ts`), so folds and the cursor survive.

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
3. If you have an NVIDIA/Intel GPU: an `hls` job file with `hardware: nvenc` (and `codec: hevc`)
   to validate the hardware option names. Fix in `metopsis-core/.../media/hardware/*`.
4. Make `ProcessExecutionTest` runnable on Windows or get the Linux CI running.

### 7.1 ~~Phase 6: server~~ — done 2026-12-06 (as specified below, except the Java client)
- Spring Boot 4.x, Jackson 3 (`tools.jackson`), jakarta.validation on DTOs/config properties.
- Starter (now the server's `EngineConfiguration`): `metopsis.engine.pools.*`, `metopsis.ffmpeg.home`,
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

### 7.1b Open questions for the user (from the sources review, 2026-12-07)
1. **An `hls` job writing over an existing `master.m3u8`** is never refused: a job file (or two
   batches, the second placed before the first's package exists) can replace a package and drop
   the tracks merged into it. Proposal: refuse it at compile time unless `replace: true`, like
   track folders. Changes what `hls` does today, so it is the user's call.
2. **`extract` overwrites its output** (`-y`, idempotent retries). The Sources page names files
   apart from existing ones, but a job file does not. Proposal: refuse an existing output at
   compile time unless `replace: true`, keep `-y` at run time.
3. The HLS planner matches `audio.languages` through ISO 639-1, so a language without one (`haw`,
   `yue`) matches no track (`No audio track matches`), although its folder is named after the tag.
   The Sources page refuses those for audio-only packages; the planner itself is unchanged.

### 7.1a Open questions for the user (from the Phase 6 review)
1. ~~Bind to localhost in open mode~~: rejected, see §4 "Network binding". Still open, optional:
   a path allow-list under `jobs-directory` plus `-protocol_whitelist file,pipe` for job files
   submitted over the API (limits what an open server can be made to read, write or fetch).
2. ~~SSE auth for the UI~~: decided, fetch-based SSE client (§4).

### 7.2 ~~Phase 7: CLI client mode~~ — done 2026-12-06, removed 2026-12-09 (§4)
`metopsis jobs list|get|cancel|retry|logs -f`, `metopsis jobs submit -f batch.yaml [--wait]`,
kubectl-style contexts in `~/.config/metopsis/config.yaml`, output `-o table|json|yaml`, same exit
codes. Built as planned, with two changes: the Java client is its own module (`metopsis-client`),
because `metopsis-api` is dependency-free and a client needs JSON; and tokens come only from
environment variables named by the context (`token-env`), never stored or passed on the command
line. Not done: shell completion scripts, `-o` for `logs -f` (text only).

### 7.3 ~~Phase 8: UI (`metopsis-ui`)~~ — done 2026-12-06
Built as planned below, with these differences: the jobs table filters by status, group and
name/id, not by pool; job detail shows progress percent and FFmpeg's progress detail line, not
separate ETA/fps/speed fields; the submit page sends variables as `?var=` and shows the dry-run
plan. TanStack Table v9 and react-router v8 are new majors: watch their changelogs.
Open: a real-browser pass (§3), OIDC against Keycloak, and the login choices in §5 to confirm.

**UI rebuild (2026-12-06, asked by the user: "the UI is not professional", modelled on their
Config Studio, `csv-diff/tools/config-editor`):** the whole app now sits in a shadcn sidebar
shell (`src/app/`: AppShell, AppSidebar, CommandPalette with a command registry pages add to),
every page in the `Page` compound component (header with breadcrumb and actions, body). The
submit page became the **job builder** (`src/features/builder/`): the YAML text is the single
source of truth (`model/yamlDoc.ts` edits the `yaml` Document in place, comments kept); forms are
`Bound.*` compound fields under a `Bound.Scope` path; problems (`model/problems.ts`) are checked in
the browser and point at section, job, field and text range; undo/redo with zundo (one step per
burst of 600 ms); dry run and submit go through `submission.ts` (a reply older than the text is dropped). The
browser checks read values as the server parser does (durations, enum case and aliases); where
they still disagree, a passed dry run of the same text and variables allows the submit. Checked in headless Chrome
against a real server (screenshots of every page, the HLS form, a dry run, light/dark, the
palette; no console errors). Not checked: phone widths, keyboard-only use, OIDC.

React + Vite + TS + **shadcn/ui** (custom components only where shadcn has none), **Zustand** for
state: one jobs store, filled from `GET /api/jobs` and patched by the single event-stream hook
(keep the snapshot with the higher `version`; on `reset`, refetch). Requests go through a small
typed fetch client generated from `openapi.json`; no second cache library unless a real need shows.
- Jobs page: shadcn data-table (filters: status, group, pool; bulk cancel; progress bars).
- Job detail: progress/ETA/fps/speed, FFmpeg command, live log tail, retries, dependency graph
  (**custom**, `@xyflow/react` styled with shadcn tokens).
- Submit page: YAML editor (**custom**, CodeMirror + the bundled JSON Schema) + dry-run preview.
- Pools page: shadcn charts. Built by `frontend-maven-plugin` into the server's static resources.

### 7.4 Later
- Server library: layout, identity and source browsing are done; port library scanning from old
  metopsis (its HMAC playlist URLs are replaced by the playback tokens),
  `FileAlterationMonitor` (commons-io) for NFS/SMB. A library page listing titles and their
  packages could build on `LibraryLayout`. Image subtitles (PGS) into a package would need OCR.
  Optional: TMDB lookup for canonical titles (needs a key; sends titles out).
- `core.hls`: the master parser is done (strict, for merges); a media-playlist model and
  **measured** `BANDWIDTH` from real segment sizes remain. Track jobs could later merge without
  re-planning when the package is on another machine (today the master must be reachable at
  compile time for the folder check, else only the file's own jobs are checked).
- ~~JDBC `JobStore` (PostgreSQL first)~~ — done 2026-12-09, then removed the same day with the
  restructure (§4): persistence is the integrator's, through listeners.
- ~~HLS playlist security~~ — done 2026-12-10: opaque signed URLs, AES-128 packages, nginx in
  `deploy/hls-nginx`, the Playback page (§4). Next there: key rotation tooling (a new token key
  invalidates every link at once; no dual-key window yet), per-viewer concurrency limits, DRM
  (Widevine/FairPlay, needs CBCS packaging and a licence server), a CDN-edge validator.
- Core I/O adapters: stdin/stdout pipes (`Input.fromStream`, `Output.toStream`), with the progress
  channel moved off stdout when stdout carries media; then NUT frame I/O.
- HDR on GPU profiles (libplacebo/`tonemap_opencl`), HDR10 passthrough for HEVC/AV1, DASH manifests,
  a `transcode` task type, runtime (not compile-time) HLS planning for inputs produced by earlier
  jobs.
- When JDK 28 is GA (March 2027) and we move to it: optional `StructuredTaskScope` inside the engine (no API change).

---

## 8. Where things are

```
pom.xml                                  parent: java.release=25, versions, enforcer, -Pformat, -Prelease
metopsis-core/…/core/                    FFmpeg, FFprobe, FFmpegBinary, Version, Capabilities
              …/core/command/            FFmpegCommand, Input, Output, Option, StreamSpecifier, GlobalOptions
              …/core/filter/             Filter, FilterChain, FilterGraph, Filters, FilterEscaping
              …/core/execution/          Execution, ExecutionOptions (+ Builder), ExecutionResult (sealed), Progress
              …/core/probe/              ProbeResult, StreamInfo (sealed), VideoStream, …
              …/core/internal/process/   ProcessExecution, StopEscalation, PipeDrainer, StdoutHandler (sealed), StderrLog
              …/core/hls/                MasterPlaylist, Rendition, VariantStream, PlaylistWriter, PlaylistParser
                                         (facade over MasterPlaylistReader, AttributeList), MasterUpdate
              …/core/media/              VideoCodec (with its CodecLevelTable), CodecLevel, Requirements
              …/core/media/hardware/     HardwareProfile (sealed; shared defaults): Cpu, Nvenc, Vaapi, Qsv, VideoToolbox
              …/core/media/ladder/       Ladder, Rung, LadderPlanner, VideoRendition
              …/core/media/packaging/    HlsRequest (+ Builder), HlsPlanner (facade), HlsPlan, PackagingStep, HlsPackager,
                                         PackageLayout, TrackSelector (Audio/Subtitle), EncodingStrategy, MasterComposer
              …/core/media/extract/      StreamExtraction (facade), Container, Extractor (per stream kind)
              …/core/media/packaging/    (encryption) HlsEncryption, ContentKeys, SegmentEncryptor; core/hls SessionKey
              src/test/…/core/testing/   TestMedia (lavfi fixtures, in the test-jar)
metopsis-engine/…/engine/                JobEngine (builder), Job, JobSpec, JobGraph, JobEvent, JobListener, EngineConfig, RetryPolicy,
                                         JobTable, ReadyQueue, Pools, JobRunner, Outcome, DependencyTracker, EventPublisher, LogTails
              …/engine/task/             TaskPayload, TaskHandler, TaskRegistry, FFmpegTask, WriteFileTask, WriteMasterTask, UpdateMasterTask,
                                         WriteKeyTask, EncryptSegmentsTask
              …/engine/hls/              HlsJobs (plan → graph)
              …/engine/jobfile/          JobFileParser, JobReader, TaskReader(s), JobFileCompiler, TaskCompiler, GraphAssembly,
                                         TrackFolderCheck, JobFile; resources: metopsis-v1.schema.json
              …/engine/json/             JsonPayloadCodec
metopsis-cli/…/cli/                      Main, Run/Validate/ProbeCommand, BatchRunner, ProgressView, Glyphs
metopsis-server/…/server/config/         EngineConfiguration, MetopsisProperties, health, metrics
                …/server/api/            JobsController, JobViews, ApiExceptionHandler, OpenApiConfiguration; view/ (wire records)
                …/server/events/         JobEventHub (ring buffer, resume), EventsController (SSE)
                …/server/library/        NameParser, LayoutTemplate, LibraryLayout, MediaRoots, LibraryService
                …/server/security/       SecurityConfiguration (oidc profile), JwtRolesConverter
                …/server/playback/       PlaybackTokens, PlaybackPackages, PlaybackService (links), PlaybackChecks, PlaybackController
                …/server/ui/             UiConfiguration (SPA routes, cache headers), UiController (ui-config, job-file schema)
                resources/               application.yaml, application-oidc.yaml
                src/main/ui/src/api/     openapi.json (committed contract), client.ts (openapi-fetch + token), types.ts
                src/main/ui/src/…        store/, live/, auth/, app/ (shell), features/builder/, pages/, components/
deploy/hls-nginx/                        compose.yaml, nginx.conf, njs/hls_secure.js, test-vectors.json, test/selftest.js, env.example
src/main/ui/src/features/playback/      (under metopsis-server) PlaybackPage, Player (hls.js), model.ts
examples/jobs/movie.yaml                 annotated job file (also add-tracks.yaml)
website/                                 Docusaurus 3 docs for integrators of core and engine (npm run build / start;
                                         published manually: Actions → Publish docs (wrangler, website/wrangler.jsonc)
                                         to the Worker metopsis-docs, https://metopsis-docs.rogert-rekaj.workers.dev)
                                         not part of the Maven build). Examples compile against the current API (2026-12-10)
.gitlab-ci.yml                           `maven:3.9-eclipse-temurin-25` (JAVA_IMAGE variable) and FFmpeg 8
.github/workflows/release-libraries.yml  manual: builds main, deploys parent, bom, core, engine (-Prelease: sources, javadoc)
                                         to GitHub Packages of rogeert/metopsis, tags v<version>, GitHub release.
                                         Verified locally with a file deploy; never run on GitHub yet
```

---

## 9. Environment for local work
- JDK 25+, Maven 3.9+, FFmpeg 8.x with `ffmpeg` and `ffprobe` in the same directory
  (`METOPSIS_FFMPEG_HOME`, `-Dmetopsis.ffmpeg.home`, or `PATH`).
- `mvn verify -DskipITs` runs without FFmpeg; unit tests needing FFmpeg skip themselves.
- Node 22+ for the UI phase.
- **This Windows machine**: `java` on PATH is Corretto 25.0.1
  (`C:\Program Files\Amazon Corretto\jdk25.0.1_8`), which is what builds now; IntelliJ's project
  SDK must be a JDK 25. FFmpeg 8.0 comes from Chocolatey
  (`C:\ProgramData\chocolatey\bin`, shims). git: LF line endings pinned by `.gitattributes`.
