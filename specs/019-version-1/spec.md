# Feature Specification: Version 1.0

**Feature**: `019-version-1`

**Created**: 2026-12-24

**Status**: Built, not released

**Input**: The owner on 2026-12-24: "approved, what is next", after the proposal to prepare version 1.0.

## Rules

- From 1.0 on, the public API follows semantic versioning. The documentation page "Compatibility" says what a minor version may still change. Every open enum and growing record says so in its Javadoc.
- The published modules are `metopsis-bom`, `metopsis-parent`, `metopsis-core`, `metopsis-engine` and `metopsis-spring-boot-starter`. The CLI is a test bench and isn't published.
- Releases are on GitHub, not on Maven Central (the owner, 2026-12-25). The workflow "Release" is started by hand. It tests everything with FFmpeg first, then publishes to GitHub Packages and makes a GitHub release with the jars, their sources and Javadoc.
- The group ID is `io.github.rogeert`, chosen by the owner on 2026-12-24, who doesn't own metopsis.com. The packages and the module names stay `com.metopsis`, and are fixed from 1.0 on.
- The license is Apache 2.0, chosen by the owner on 2026-12-24.
- Javadoc with a broken link or tag fails the release build.

## Decisions of the reviewer

| Question | Decision | Why |
|---|---|---|
| `JobSnapshot` and `EngineSettings` as records? | No, final classes. | Both will get more values. A record would then break everybody who creates one. |
| `MediaInfo`, the streams, `Chapter`, `Progress`, `RunResult`, `JobFailure`, `JobAttempt`? | They stay records. | Tests of users need to create them. The Javadoc says that components may be added. |
| Names of the Java modules | `com.metopsis.core`, `com.metopsis.engine`, `com.metopsis.spring` | Without them, Java takes the names from the file names, which aren't stable. |
| `HlsPackage.of(Path, MediaInfo, Path)` | Removed; `of(MediaInfo, Path)` does the same. | Two paths are easy to swap, and the film was given twice. |
| `addOrReplace()` | Now `addToExistingOrReplace()`. | It belongs to `addToExisting()`. |
| `Rotation.HALF_TURN` | Now `CLOCKWISE_180`. | As the others. |
| `FFmpegFailedException.commandLine()` | Hides passwords, as `RunLog.commandLine()` does. | Exceptions end up in logs. |
| Equality | `Output` and `HlsPackage` compare by value, as commands do. A `JobRequest` doesn't, because a `TaskSource` can't be compared. | Users compare them in tests. |
