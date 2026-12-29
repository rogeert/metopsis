<div align="center">

<img src="docs/app/icon.svg" alt="Metopsis" width="112">

# Metopsis

A Java library for FFmpeg

[![Java 25+](https://img.shields.io/badge/Java-25%2B-10B981)](https://openjdk.org/projects/jdk/25/)
[![FFmpeg 6.1+](https://img.shields.io/badge/FFmpeg-6.1%2B-10B981)](https://ffmpeg.org)
[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-10B981)](LICENSE)

[Documentation](https://metopsis-docs.rogert-rekaj.workers.dev) · [Releases](https://github.com/rogeert/metopsis/releases) · [Contributing](CONTRIBUTING.md)

</div>

Metopsis provides a typed API to probe media files, run FFmpeg commands and manage them as background jobs.

```java
FFmpeg ffmpeg = FFmpeg.find();

FFmpegCommand command = FFmpegCommand.of(
        Input.of(Path.of("input.mkv")),
        Output.of(Path.of("output.mp4")).videoCodec(VideoCodec.H264).crf(23).audioCodec(AudioCodec.AAC));

try (JobEngine engine = JobEngine.create(ffmpeg)) {
    Job job = engine.submit("Convert input.mkv", command);

    System.out.println(job.await().state());   // COMPLETED
}
```

## Features

- **Typed commands:** codecs, formats and filters are enums and methods. `option(...)` accepts any other FFmpeg option.
- **Job engine:** queue, priorities, dependencies, retries, time limits, progress and listeners.
- **HLS:** packages in H.264, H.265 or AV1 with several resolutions, languages, subtitles and AES-128 encryption, and previews for the seek bar.
- **Recipes:** audio extraction, thumbnails, trimming and joining in one call.
- **Hardware encoding:** NVIDIA, AMD and Apple.
- **Spring Boot starter:** `FFmpeg` and `JobEngine` as beans, with health and metrics.
- **Few dependencies:** core and engine only need `slf4j-api`.

## Requirements

- Java 25 or later
- FFmpeg and ffprobe 6.1 or later, on the `PATH` or in the folder that `METOPSIS_FFMPEG_HOME` names

## Installation

Metopsis is published to [GitHub Packages](https://github.com/rogeert/metopsis/packages), which requires a GitHub login. Create a [personal access token (classic)](https://github.com/settings/tokens) with the scope `read:packages`, and `repo` while this repository is private. Add it to `~/.m2/settings.xml`:

```xml
<servers>
  <server>
    <id>metopsis</id>
    <username>YOUR_GITHUB_NAME</username>
    <password>YOUR_TOKEN</password>
  </server>
</servers>
```

Then add the repository, the BOM and a module to `pom.xml`:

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

| Module | Contents |
| --- | --- |
| `metopsis-core` | Probing, commands, recipes and HLS |
| `metopsis-engine` | The job engine; includes `metopsis-core` |
| `metopsis-spring-boot-starter` | Auto-configuration for Spring Boot 4.0 to 4.2; includes both |
| `metopsis-bom` | Matching versions of all modules |

The JAR files are also attached to each [release](https://github.com/rogeert/metopsis/releases). For Gradle, see the [documentation](https://metopsis-docs.rogert-rekaj.workers.dev/#installation).

## Usage

Create an HLS package:

```java
MediaInfo film = ffmpeg.probe(Path.of("input.mkv"));

ffmpeg.run(HlsPackage.of(film, Path.of("stream"))
        .sizes(HlsSize.P1080, HlsSize.P720));   // stream/master.m3u8
```

Extract the audio, or a thumbnail:

```java
ffmpeg.run(Recipes.audioOnly(film, Path.of("audio.mp3")));
ffmpeg.run(Recipes.thumbnail(film, Path.of("thumbnail.jpg")));
```

Submit a job with retries, and follow its progress:

```java
engine.addListener(job -> System.out.println(job.name() + ": " + job.state()));

engine.submit(JobRequest.of("Convert input.mkv", command)
        .withPriority(JobPriority.HIGH)
        .withRetries(3, Duration.ofMinutes(1)));
```

Encode on the graphics card if there is one:

```java
VideoEncoder encoder = ffmpeg.graphicsCardOrProcessor(VideoCodec.H264);

Output.of(Path.of("output.mp4")).videoEncoder(encoder).crf(23);
```

## Documentation

| Topic | |
| --- | --- |
| [Basic usage](https://metopsis-docs.rogert-rekaj.workers.dev/basic-usage) | Probing, commands, progress and stopping |
| [Examples](https://metopsis-docs.rogert-rekaj.workers.dev/examples) | Filters, bitrates and several outputs |
| [Jobs](https://metopsis-docs.rogert-rekaj.workers.dev/jobs) | States, dependencies, retries and saving jobs in a database |
| [Recipes](https://metopsis-docs.rogert-rekaj.workers.dev/recipes) | Audio, thumbnails, trimming and joining |
| [Streaming](https://metopsis-docs.rogert-rekaj.workers.dev/streaming) | HLS tracks, folders and encryption |
| [Graphics card](https://metopsis-docs.rogert-rekaj.workers.dev/graphics-card) | Supported hardware and its limits |
| [Spring Boot](https://metopsis-docs.rogert-rekaj.workers.dev/spring-boot) | Beans, settings, testing and shutdown |
| [Errors](https://metopsis-docs.rogert-rekaj.workers.dev/errors) | Exceptions and common causes |
| [Logging](https://metopsis-docs.rogert-rekaj.workers.dev/logging) | Logger names, levels and the job number |
| [Compatibility](https://metopsis-docs.rogert-rekaj.workers.dev/compatibility) | What can change between versions |

## AI agents

The skill in [skills/metopsis](skills/metopsis/SKILL.md) teaches coding agents, such as Claude Code, Codex and Cursor, to use Metopsis. Run this in the project that uses the library:

```sh
npx skills add rogeert/metopsis --skill metopsis
```

## Existing files

Metopsis doesn't replace existing outputs unless `overwrite()` is called. FFmpeg names some files itself, such as the segments of `-f hls` and `-f dash`, the targets of `-f tee` and names with `-strftime`. These aren't protected, so write them to a separate folder.

## Contributing

[CONTRIBUTING.md](CONTRIBUTING.md) describes how to build, test and release Metopsis. [`metopsis-cli`](metopsis-cli/README.md) is a small program to try the library by hand. It isn't part of the releases.

## License

Metopsis is available under the [Apache License 2.0](LICENSE).
