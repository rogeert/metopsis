---
name: verify
description: Build and test the whole Metopsis reactor, then triage and fix failures. Use at the start of a session, after a phase, or when asked to check the build.
argument-hint: "[module]"
allowed-tools: Bash(mvn *) Bash(java *) Bash(ffmpeg *) Bash(ffprobe *) Read Grep Glob Edit
---

# Verify the build

If an argument is given, verify only that module: `mvn -q -pl <module> -am verify`.

1. **Environment**: `java -version` (expect 28), `mvn -v`, `ffmpeg -hide_banner -version | head -1`
   (expect 8.x; `ffprobe` must sit in the same directory). Report deviations, but continue.
2. **Build without FFmpeg-dependent tests first**: `mvn -B verify -pl '!metopsis-it'`.
3. **Then everything**: `mvn -B verify`.
4. For each failure, find the root cause before editing:
   - *Resolution errors* (plugin/dependency not found): check the real latest version
     (`mvn versions:display-plugin-updates versions:display-dependency-updates`) and fix the
     property in the parent `pom.xml`.
   - *Compiler errors on a new JDK*: fix the code; don't lower `java.release` or drop `-Werror`.
   - *JPMS/Surefire test errors*: try `<useModulePath>false</useModulePath>` for that plugin before
     restructuring.
   - *FFmpeg behaviour differences* (8.x vs the 6.1 the code was verified with): reproduce with the
     exact command line from the failure (`ExecutionResult.commandLine()`), check
     `ffmpeg -h encoder=…/filter=…/muxer=…`, fix the model, and keep or adjust the test.
5. Re-run until green. Don't skip or delete tests to get green; if a test is wrong, explain why
   before changing it.
6. Update `HANDOFF.md` §3 (verification status) with what is now verified, and §2 test counts.
7. Summarize: what was broken, what changed, what is still unverified.
