# Quickstart: checking the finished piece

For use once the code exists. Expected behaviour is in [spec.md](spec.md).

## Before you start

Java 25, and FFmpeg on the `PATH` for the integration tests.

## Checks

1. **Everything passes**: run `.\mvnw verify`. No test is skipped.
2. **It builds without FFmpeg**: run it again with FFmpeg off the `PATH` and `METOPSIS_FFMPEG_HOME` not set. Only the integration tests are skipped.
3. **The examples work**: put the usage examples from the spec in a small project that depends only on `metopsis-core`, and run them on a file of your own.
4. **The missing-FFmpeg error helps**: call `FFmpeg.in(Path.of("nowhere"))`. The message says where it looked and what to do.
5. **Nothing is left behind**: stop a long conversion with `stop()`, then another with Ctrl+C. Task Manager shows no `ffmpeg`, and the first file plays.
