---
name: metopsis
description: Write Java code with Metopsis, a library that runs FFmpeg. It converts, compresses, trims, joins and probes video and audio, makes thumbnails and HLS packages, and runs FFmpeg as background jobs, also in Spring Boot. Use when a project depends on io.github.rogeert:metopsis-* or imports com.metopsis, or when the user asks for Metopsis.
license: Apache-2.0
---

# Metopsis

A Java library that runs FFmpeg: typed commands, ready-made recipes, HLS packages and a job engine. Written for version 1.0.0.

Needs Java 25 or later, and FFmpeg and ffprobe 6.1 or later, on the `PATH` or together in the folder that `METOPSIS_FFMPEG_HOME` names.

## References

Read the one that fits the task before you write code:

| File | Read it for |
| --- | --- |
| [references/commands.md](references/commands.md) | Codecs, quality, filters, stream selection, recipes, graphics cards |
| [references/hls.md](references/hls.md) | HLS: sizes, codecs, languages, subtitles, encryption, adding tracks; previews for the seek bar |
| [references/jobs.md](references/jobs.md) | Queue, retries, dependencies, listeners, saving jobs in a database |
| [references/spring-boot.md](references/spring-boot.md) | Beans, properties, health, metrics, testing, shutdown |

Don't guess a method that isn't in these files. Look it up in the sources of the installed JAR, its Javadoc or the [documentation](https://metopsis-docs.rogert-rekaj.workers.dev).

## Installation

| Artifact | Contents |
| --- | --- |
| `metopsis-core` | Probing, commands, recipes, HLS and seek-bar previews |
| `metopsis-engine` | Background jobs; includes core |
| `metopsis-spring-boot-starter` | `FFmpeg` and `JobEngine` as beans, for Spring Boot 4.0 to 4.2; includes both |

The library is on GitHub Packages, not on Maven Central:

```xml
<repositories>
  <repository>
    <id>metopsis</id>
    <url>https://maven.pkg.github.com/rogeert/metopsis</url>
  </repository>
</repositories>

<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>io.github.rogeert</groupId>
      <artifactId>metopsis-bom</artifactId>
      <version>1.0.0</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>io.github.rogeert</groupId>
    <artifactId>metopsis-engine</artifactId>
  </dependency>
</dependencies>
```

Gradle:

```kotlin
repositories {
    mavenCentral()
    maven("https://maven.pkg.github.com/rogeert/metopsis") {
        credentials {
            username = System.getenv("GITHUB_ACTOR")
            password = System.getenv("GITHUB_TOKEN")
        }
    }
}

dependencies {
    implementation(platform("io.github.rogeert:metopsis-bom:1.0.0"))
    implementation("io.github.rogeert:metopsis-engine")
}
```

GitHub Packages needs a login. Maven reads it from a `<server>` with the id `metopsis` in `~/.m2/settings.xml`: the GitHub user name, and a personal access token (classic) with the scope `read:packages`, and `repo` if the repository is private. A 401 or 403 means that this is missing. Ask the user to add the token themselves; never put it into the project.

The Java packages are `com.metopsis.core` and `com.metopsis.engine`, unlike the group ID.

## Basic use

```java
import com.metopsis.core.*;
import com.metopsis.engine.*;
```

```java
FFmpeg ffmpeg = FFmpeg.find();
MediaInfo info = ffmpeg.probe(Path.of("input.mkv"));

FFmpegCommand command = FFmpegCommand.of(
        Input.of(Path.of("input.mkv")),
        Output.of(Path.of("output.mp4"))
                .videoCodec(VideoCodec.H264)
                .crf(23)
                .audioCodec(AudioCodec.AAC));

ffmpeg.run(command.expectedLength(info.duration().orElseThrow()), progress ->
        progress.percent().ifPresent(percent -> System.out.printf("%.0f %%%n", percent)));
```

The same command as a background job:

```java
try (JobEngine engine = JobEngine.create(ffmpeg)) {
    JobSnapshot result = engine.submit("Convert input.mkv", command).await();

    if (result.state() != JobState.COMPLETED) {
        System.err.println(result.failure().map(JobFailure::message).orElse("Not completed"));
    }
}
```

## Choosing the API

1. `Recipes` for audio extraction, thumbnails, trimming and joining.
2. `HlsPackage` for HLS, and `SeekBarPreviews` for the pictures above a seek bar. Don't build HLS with `-f hls`.
3. `FFmpegCommand` with the methods of `Input`, `Output`, `VideoFilter` and `AudioFilter` for everything else.
4. `option(name, values...)` for an FFmpeg option without a method.
5. `FFmpegCommand.raw(...)` only if nothing above can express it.

Run it with `ffmpeg.run(...)` if the caller waits for the result. Use `JobEngine` for web requests, several files or anything that needs a queue, progress or retries.

## Rules

- **One `FFmpeg` and one `JobEngine` per application.** Both are thread-safe. Close the engine at the end, not after each job.
- **Everything is immutable.** `command.overwrite()` returns a new command; use the return value.
- **Existing outputs are never replaced** unless `overwrite()` is called: the run fails before it writes. Call it only if replacing is wanted. Don't delete the file beforehand.
- **`probe`, `run`, `await` and `graphicsCardOrProcessor` throw `InterruptedException`.** Pass it on, or restore the interrupt with `Thread.currentThread().interrupt()`.
- **`ffmpeg.run` and `ffmpeg.probe` throw `FFmpegFailedException`**, for `probe` also if the file isn't a media file. Its message names the cause and a solution. **`job.await()` doesn't throw** if the job failed: check `state()`.
- **`FFmpegRun` from `ffmpeg.start` must be closed**, with try-with-resources. Closing it stops FFmpeg.
- **Many values are `Optional`.** A live stream or a damaged file has no duration, and a file can have no audio or video. Check `videoStreams()` and `audioStreams()` instead of assuming one.
- **Pass each argument on its own**, without quotes for a shell: `.option("-metadata", "title=My film")`.
- **Don't set** `-y`, `-n`, `-nostdin`, `-progress`, `-stats` or `-loglevel`. Metopsis does that.
- **FFmpeg doesn't create folders.** Create the folder of an output first; for `HlsPackage`, the folder around its own.
- **No pipes.** Inputs and outputs are files or URLs, not `-`, `pipe:` or Java streams. Save an upload to a file first.
- **A `switch` over an enum needs a `default`**, because new codecs and formats can be added. Only `JobState` and `RunResult.Ending` stay as they are.
- **Don't start FFmpeg with `ProcessBuilder`** next to Metopsis.

## Errors

| Message or exception | What to do |
| --- | --- |
| `trim` or `join` never ends | FFmpeg 7.1 can hang on parts without sound. Use 6.1, or 8 and later. `withTimeLimit` ends such a job |
| `FFmpegUnavailableException` | Install FFmpeg 6.1 or later, or set `METOPSIS_FFMPEG_HOME` or `FFmpeg.in(folder)` |
| The output exists | Choose another name, or call `overwrite()` |
| `IllegalArgumentException` from `FFmpegCommand.of` | Settings that don't fit together, such as `crf` with `copyVideo` |
| Unknown encoder | This build of FFmpeg doesn't have it: choose another codec or build |

`FFmpegFailedException` also has `errors()`, `exitCode()` and `commandLine()`. For FFmpeg's own messages in the log, set the logger `com.metopsis.ffmpeg` to DEBUG.

## Check your work

Compile the code and run it once with a real file. A short test file:

```java
ffmpeg.run(FFmpegCommand.of(
        List.of(
                Input.of("testsrc2=size=1280x720:rate=30").option("-f", "lavfi").duration(Duration.ofSeconds(5)),
                Input.of("sine=frequency=440").option("-f", "lavfi").duration(Duration.ofSeconds(5))),
        List.of(Output.of(Path.of("test.mp4"))
                .videoCodec(VideoCodec.H264)
                .pixelFormat(PixelFormat.YUV420P)
                .audioCodec(AudioCodec.AAC))));
```

Then probe the result and compare its duration, size and streams with what was asked for.
