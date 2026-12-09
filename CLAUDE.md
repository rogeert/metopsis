# Metopsis

Java 25 (LTS) Maven project of four modules (plus `metopsis-bom`):
- `metopsis-core`: the FFmpeg CLI wrapper replacing Jaffree (command model, execution, probe), HLS
  playlists (`core.hls`) and media recipes (`core.media`: ladders, hardware profiles, packaging,
  extraction);
- `metopsis-engine`: the single-process job engine (jobs in RAM, listeners for persistence) and
  YAML job files (`engine.jobfile`);
- `metopsis-cli`: `run`, `validate`, `probe` on a local engine;
- `metopsis-server`: Spring Boot, with the React/shadcn UI in `src/main/ui` bundled into the jar.

**Read `HANDOFF.md` at the start of a session**: module status, what has never been verified,
decisions made with the user, design invariants, and the roadmap. Keep it current: update it when
a phase lands, a decision changes, or something gets verified.

## How to work here

- Act as a principal Java & media-systems engineer: pragmatic, direct, opinionated with explicit
  trade-offs. Push back on anti-patterns (blocking I/O on hot paths, leaked processes or native
  memory, `Runtime.exec`, fragile FFmpeg defaults) and offer the hardened alternative.
- Decisions listed in `HANDOFF.md` §4 were made with the user. Don't change them silently; propose
  and ask.
- Prefer verifying over assuming: when a fact is version-dependent (FFmpeg options, plugin
  versions, JDK features), check it (run it, read `ffmpeg -h encoder=…`, read the docs).
- Every behaviour change comes with a test. Integration behaviour involving FFmpeg goes in an
  `*IT` test of the module, which skips itself when FFmpeg is missing.
- Finish a change by running the relevant module's tests; finish a phase by running `mvn verify`.

## Agents

Features go through **`/orchestrate <request>`** (`.claude/skills/orchestrate`): the main session
plans with the `architect`, hands slices to engineers, then tests, reviews, looks and documents.
Small fixes (one or two files) stay in the main session. Subagents (`.claude/agents/`), by model:

| Model | Agents | Why |
|---|---|---|
| opus | `architect`, `metopsis-reviewer`, `ffmpeg-specialist` | judgement: plans, subtle bugs, FFmpeg behaviour |
| sonnet | `java-engineer`, `ui-engineer`, `browser-verifier` | writing code and driving the UI |
| haiku | `test-runner`, `docs-keeper` | mechanical: run and summarise, update docs from facts |

UI checks run the server on port **8091** with `tools/ui-check/shot.mjs`; port 8080 is the user's
own server and is never touched.

## Build & test

```bash
mvn verify                                   # everything (integration tests need FFmpeg 8)
mvn verify -DskipITs                         # no FFmpeg needed
mvn -pl metopsis-engine -am verify           # one module and what it depends on
mvn -pl metopsis-cli -am package -DskipTests && java -jar metopsis-cli/target/metopsis.jar --help
mvn -Pformat spotless:apply                  # formatting (opt-in: formatters lag new JDKs)
```

FFmpeg lookup: `-Dmetopsis.ffmpeg.home`, then `METOPSIS_FFMPEG_HOME`, then `PATH` (ffmpeg and
ffprobe must be in the same directory).

## Code rules

- **Modern Java, no Lombok**: records, sealed interfaces, pattern-matching `switch` (exhaustive, no
  `default` on sealed types), virtual threads. Immutable values with `with…` methods; validate in
  compact constructors.
- **No JPMS** (decided with the user, 2026-12-09): no `module-info`; `…internal…` packages are
  still not API. Compiler runs with `-Xlint:all -Werror` (minus `processing`, `serial`): no
  warnings allowed. Public classes need explicit constructors (lint `missing-explicit-ctor`).
- **Exceptions**: unchecked, rooted at `MetopsisException`. `InterruptedException` is declared
  where blocking happens and is never swallowed: restore the flag or propagate.
- **Logging**: SLF4J API only in libraries, parameterized messages, no string concatenation in log
  calls. FFmpeg's own stderr goes to logger `com.metopsis.ffmpeg`, one level below FFmpeg's.
- **Dependencies**: core has none but SLF4J. Adding a dependency anywhere needs a reason in the
  README dependency table. Versions only in the parent POM.
- Names that describe behaviour; small classes; no speculative abstraction. Javadoc explains *why*
  and contracts, not what the code obviously does.

## FFmpeg rules (hard-won; see `.claude/rules/ffmpeg.md`)

- Build commands with the model (`FFmpegCommand`, `Input`, `Output`, `FilterGraph`), never strings.
- Always explicit `-y`/`-n`; always explicit stream mapping; never `-pix_fmt` on zero-copy GPU paths.
- Never trust exit code 0 alone: fatal log lines mean failure.
- Never leave a process behind: `try (Execution e = …)`, cancel = `q` → SIGTERM → tree kill.

## Don't

- Don't reintroduce Jaffree, Lombok, Jackson in the engine, a polling scheduler, or a job store
  inside the engine (persistence is the integrator's, through listeners).
- Don't put application concerns (library scanning, HMAC URLs) into core or engine.
- Don't add `application*.properties`: Spring config is YAML only.
- Don't let ffmpeg write the master playlist; it is written from the plan.
- Don't commit generated media; tests generate it with lavfi sources.
