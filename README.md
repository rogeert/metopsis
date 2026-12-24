# Metopsis

A Java library for FFmpeg: read media files, convert them with typed commands, and run the work as jobs that you can watch, stop and wait for.

- **Typed:** codecs, formats and options are enums and methods, not text. For everything else, `option(...)` takes any FFmpeg option.
- **Jobs:** submit as many as you like. The engine runs a few at once, and reports progress and every change.
- **Safe:** it replaces no file unless you say so, stops FFmpeg when your program exits, and its error messages say what to do.
- **Small:** no framework needed. The only dependency is `slf4j-api`. There is a starter for Spring Boot.

More examples are in the [documentation](docs/content/docs/index.mdx). [docs/README.md](docs/README.md) says how to open it as a website.

## Add it to a project

The packages are in this repository's [GitHub Packages](https://github.com/rogeert/metopsis/packages). GitHub asks for a login even to read them: a [personal access token](https://github.com/settings/tokens) (classic) with the rights `read:packages` and, while this repository is private, `repo`, in `~/.m2/settings.xml`:

```xml
<servers>
  <server>
    <id>metopsis</id>
    <username>your GitHub name</username>
    <password>the token</password>
  </server>
</servers>
```

In the `pom.xml`, add the repository, import the BOM and pick a module:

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
    <artifactId>metopsis-engine</artifactId> <!-- or only metopsis-core, or metopsis-spring-boot-starter -->
  </dependency>
</dependencies>
```

The jars are also on the page of each [release](https://github.com/rogeert/metopsis/releases). To use the newest code instead, run `./mvnw install` here and take the version in `pom.xml`.

| Module | Take it for |
| --- | --- |
| `metopsis-core` | Reading files and running FFmpeg: commands, recipes, streaming. |
| `metopsis-engine` | The same, and many jobs. |
| `metopsis-spring-boot-starter` | The same in Spring Boot, with everything set up. |
| `metopsis-bom` | The versions of the three, so that they fit together. |

There is also [`metopsis-cli`](metopsis-cli/README.md), a small program to try the library by hand. No project needs it.

## Run a command

```java
FFmpeg ffmpeg = FFmpeg.find();

MediaInfo movie = ffmpeg.probe(Path.of("movie.mkv"));
movie.duration().ifPresent(System.out::println);

FFmpegCommand command = FFmpegCommand.of(
        Input.of(Path.of("movie.mkv")),
        Output.of(Path.of("movie.mp4")).videoCodec(VideoCodec.H264).crf(23).audioCodec(AudioCodec.AAC));

ffmpeg.run(command);
```

`run` waits for the end, and throws an `FFmpegFailedException` if it fails. Its message says what to do, and `errors()` holds what FFmpeg logged. `ffmpeg.run(command, listener)` also reports progress. `ffmpeg.start(command)` runs in the background and can be stopped; use it in try-with-resources.

`probe`, `run` and `await` can be interrupted, so your method must declare or catch `InterruptedException`. The classes are in `com.metopsis.core` and `com.metopsis.engine`.

Make the picture smaller, and show the command without running it:

```java
FFmpegCommand small = FFmpegCommand.of(
        Input.of(Path.of("movie.mkv")),
        Output.of(Path.of("small.mp4")).videoCodec(VideoCodec.H264).maxPictureSize(1280, 720).frameRate(25));

System.out.println(small.arguments());
```

Other changes of the picture are in `VideoFilter`, such as `crop`, `deinterlace`, `logo`, `burnIn` for subtitles and `hdrToSdr`. They run in the order of the calls:

```java
Output.of(Path.of("clean.mp4"))
        .videoCodec(VideoCodec.H264)
        .videoFilter(VideoFilter.deinterlace())
        .videoFilter(VideoFilter.logo(Path.of("logo.png"), Corner.TOP_RIGHT, 20));
```

## Run jobs

With more than a few files, hand the work to a `JobEngine`. It runs some jobs at once and lets the others wait for their turn:

```java
try (JobEngine engine = JobEngine.create(FFmpeg.find())) {
    engine.addListener(change -> System.out.println(change.name() + ": " + change.state()));

    Job job = engine.submit("Holiday film", command.overwrite());   // movie.mp4 exists from above

    JobSnapshot end = job.await();
    end.failure().ifPresent(failure -> System.out.println(failure.message()));
}
```

A job can be your own command, a recipe or an HLS package for streaming.

| You want to | Call |
| --- | --- |
| Know how a job is doing | `job.snapshot()`: state, progress, times, errors |
| Wait for its end | `job.await()`, or `job.await(Duration.ofMinutes(5))` with a limit. A failure doesn't throw, so look at the state |
| Stop it | `job.stop()` |
| See the command and FFmpeg's log | `job.attempts()`, also while it runs |
| List or find jobs | `engine.snapshots()`, `engine.find(id)` |
| Hear of every change, also of progress | `engine.addListener(listener)` |
| Choose how many run at once | `JobEngine.create(ffmpeg, EngineSettings.defaults().withMaxRunning(4))` |

A job ends as `COMPLETED`, `FAILED`, `STOPPED` (shorter, but playable), `ABORTED` (files may be unusable) or `CANCELLED` (stopped before it started, or between two attempts). Closing the engine stops its jobs.

### Jobs with settings

```java
Job film = engine.submit(JobRequest.of("Film", command)
        .withPriority(JobPriority.HIGH)
        .withRetries(3, Duration.ofMinutes(1))
        .withTimeLimit(Duration.ofHours(2)));

Job pictures = engine.submit(JobRequest.of("Pictures", picturesCommand)
        .withDependencies(film));   // runs only if the film completes
```

### Jobs in a database

The engine keeps jobs in memory. To keep them across a restart, save them yourself: give each job the key of its row, and make its command when its turn comes.

```java
engine.submit(JobRequest.of("Film", () -> {
            rows.markRunning(id);
            return commandFor(id);
        })
        .withKey(new JobKey(id)));
```

While the program runs, `engine.find(new JobKey(id))` finds the job. A listener saves how it ended. After a restart, submit the unfinished rows again.

## Ready-made recipes

The usual things take one call each. Probe the film once and hand it over:

```java
MediaInfo film = ffmpeg.probe(Path.of("holiday.mp4"));

// Only the sound: .m4a, .mp3, .opus, .flac or .wav. It is copied if the format allows it.
ffmpeg.run(Recipes.audioOnly(film, Path.of("holiday.mp3")));

// One picture, or several from the whole film: holiday-01.jpg to holiday-12.jpg
ffmpeg.run(Recipes.thumbnail(film, Path.of("holiday.jpg")));
ffmpeg.run(Recipes.thumbnails(film, 12, Path.of("holiday.jpg")));

// The part from 2:00 to 5:00
ffmpeg.run(Recipes.trim(film, Duration.ofMinutes(2), Duration.ofMinutes(5), Path.of("beach.mp4")));

// Several films in one
MediaInfo party = ffmpeg.probe(Path.of("party.mp4"));
ffmpeg.run(Recipes.join(List.of(film, party), Path.of("all.mp4")));
```

- Each recipe is an ordinary `FFmpegCommand`: it reports progress, runs as a job, and replaces nothing unless you add `overwrite()`.
- `trim` is exact and encodes. `trimFast` copies in seconds without loss, but can start a few seconds early.
- `join` always encodes. The new film gets the size and the frame rate of the first one; others get black bars if needed.
- Parts and joined films have no subtitles and chapters.
- The colours of HDR films are converted for ordinary screens, here and in streams. This needs an FFmpeg with zimg, which most builds have.

## Streaming

Websites and phones play films as HLS: a folder with the film in several sizes, cut into short pieces.

```java
MediaInfo film = ffmpeg.probe(Path.of("movie.mkv"));
HlsPackage hls = HlsPackage.of(film, Path.of("movie-stream"));
ffmpeg.run(hls);
// Give players movie-stream/master.m3u8
```

All audio tracks and text subtitles come along, each in its own folder. Subtitles that are pictures, as on Blu-ray, can't be in HLS: call `withoutUnsupportedSubtitles()` to leave them out.

```text
movie-stream/
  master.m3u8
  video/1080p/  video/720p/  ...
  audio/en/     audio/de/
  subtitles/en/
```

Choose what to keep, and how the folders are called:

```java
HlsPackage chosen = HlsPackage.of(film, Path.of("movie-stream"))
        .sizes(HlsSize.P1080, HlsSize.P720)
        .audioTracks(film.audioStreams().subList(0, 1))
        .subtitleTracks(List.of())
        .audioFolders("sound/{language}");
```

The sound is AAC with 128 kbit/s, in stereo at most. `audioKbps(192)` changes the rate. `maxAudioChannels(HlsAudioChannels.SURROUND_5_1)` keeps surround sound, with 384 kbit/s.

`withoutVideo()` makes a package with sound only. The engine takes a package like any command.

Add a language or subtitles later, without encoding the picture again:

```java
MediaInfo italian = ffmpeg.probe(Path.of("italian.srt"));
ffmpeg.run(HlsPackage.of(italian, Path.of("movie-stream"))
        .addToExisting()
        .language(italian.subtitleStreams().getFirst(), "it"));
```

Encrypt video and sound, so that only players that get the key from your server can play them:

```java
HlsKey key = HlsKey.random("https://example.com/keys/movie");
ffmpeg.run(HlsPackage.of(film, Path.of("movie-stream")).encryptedWith(key));
// Your server answers that address with key.bytes(), for those who may watch
```

## On the graphics card

A graphics card encodes much faster than the processor, usually into a larger file. Ask once, and use the answer everywhere:

```java
VideoEncoder encoder = ffmpeg.graphicsCardOrProcessor(VideoCodec.H264);
System.out.println(encoder.usesGraphicsCard() ? "Graphics card" : "Processor");

ffmpeg.run(FFmpegCommand.of(
        Input.of(Path.of("movie.mkv")),
        Output.of(Path.of("small.mp4")).videoEncoder(encoder).crf(23).pixelFormat(PixelFormat.YUV420P)));
```

`HlsPackage` has `videoEncoder(encoder)` too. `ffmpeg.graphicsCard(codec)` throws if the card can't be used, and says why. These work:

| | Codecs | Needs |
|---|---|---|
| NVIDIA | H.264, H.265, AV1 on newer cards | |
| AMD on Windows | H.264, H.265, AV1 on newer cards | FFmpeg 8.0 |
| AMD on Linux | H.264, H.265, AV1 on newer cards | an FFmpeg with VA-API, and access to `/dev/dri` |
| Mac | H.264, H.265 | an Apple chip |

NVIDIA was tried on one card, with FFmpeg 9.1 on Windows. The others haven't been tried on real hardware yet.

## In Spring Boot

Add `metopsis-spring-boot-starter`, and inject what you need:

```java
@Service
class Films {

    private final FFmpeg ffmpeg;
    private final JobEngine engine;

    Films(FFmpeg ffmpeg, JobEngine engine) {
        this.ffmpeg = ffmpeg;
        this.engine = engine;
    }

    JobId sound(Path film, Path target) throws InterruptedException {
        return engine.submit("Sound of " + film.getFileName(), Recipes.audioOnly(ffmpeg.probe(film), target)).id();
    }
}
```

To follow the jobs, declare a bean that is a `JobListener`. It is connected by itself, and can use your other beans until the last change:

```java
@Component
class JobLog implements JobListener {

    @Override
    public void changed(JobSnapshot job) {
        System.out.println(job.name() + ": " + job.state());
    }
}
```

| Property | Default | What it does |
| --- | --- | --- |
| `metopsis.enabled` | `true` | `false` adds nothing to the application. |
| `metopsis.ffmpeg.home` | the `PATH` | The folder of FFmpeg. The environment variable `METOPSIS_FFMPEG_HOME` works too, without quotes in its value. |
| `metopsis.engine.max-running` | `2` | How many jobs may run at once. |
| `metopsis.engine.kept-finished` | `100` | How many finished jobs the engine still lists. |

- Without FFmpeg, the application doesn't start and says what to do. For tests on such a computer, set `metopsis.enabled=false` or replace the `FFmpeg` bean with a mock, which Mockito 5 or later can make.
- An application without a web server ends when its `main` does, and its jobs with it. Wait for them with `await()`, or set `spring.main.keep-alive=true`.
- An `FFmpeg` or `JobEngine` bean of your own replaces that of the starter.
- When the application ends, jobs are stopped. That usually takes a moment, but can take about 25 seconds; allow for it, for example with `terminationGracePeriodSeconds` in Kubernetes.
- Listeners hear of jobs that are submitted once the application has started, not of earlier ones, such as from `@PostConstruct`.
- For Spring events, one line is enough: `@Bean JobListener jobEvents(ApplicationEventPublisher events) { return events::publishEvent; }`
- Works with Spring Boot 4.0 to 4.2.

## Logging

Metopsis logs with SLF4J, so your application decides where the lines go and which are shown.

| Logger | Level | What it logs |
| --- | --- | --- |
| `com.metopsis.engine` | ERROR | Unexpected problems, with the stack trace |
| | WARN | Failed attempts and jobs, with the reason |
| | INFO | When a job starts and how it ends |
| | DEBUG | When a job is submitted or asked to stop |
| `com.metopsis.core` | WARN | Problems with a film or the system |
| | DEBUG | Each FFmpeg command and its exit code |
| `com.metopsis.ffmpeg` | DEBUG | Warnings and errors of FFmpeg |
| | TRACE | All other output of FFmpeg |

The number of the job is in the MDC as `metopsis.job`. In Spring Boot with Logback, its default, this shows it on every line, together with FFmpeg's warnings:

```yaml
logging:
  level:
    com.metopsis.ffmpeg: debug
  pattern:
    level: "%5p [job %X{metopsis.job:-}]"
```

## What it protects

Metopsis replaces no output that exists unless you call `overwrite()`. That includes numbered names such as `s-%03d.png`. Not protected are files that FFmpeg names itself, such as the segments of `-f hls` and `-f dash`, the targets of `-f tee`, names with `-strftime`, logs, and files that appear while FFmpeg runs. Use a folder of its own for these. Replacing deletes nothing: higher numbers of a longer earlier run stay.

Metopsis only ends processes that it can prove it started. If you point it at a wrapper script with another name than the program behind it, stopping by force ends the script but not that program.

If your program is killed, for example in the Task Manager, FFmpeg goes on until it is done. `job.process()` tells you while the job runs which process it is.

## Compatibility

From version 1.0 on, the numbers follow [semantic versioning](https://semver.org): only a new major version, such as 2.0, may break code that uses the public classes. A minor version may still do this:

- **Add constants to enums that list what FFmpeg or Metopsis can do**, such as `VideoCodec` or `StopReason`. Their Javadoc says so. A `switch` over them needs a `default`. The states and endings, `JobState` and `RunResult.Ending`, stay as they are.
- **Add components to the records that Metopsis fills in**: `MediaInfo`, the streams, `Chapter`, `Progress`, `RunResult`, `JobFailure` and `JobAttempt`. Reading them keeps working; calling their constructors or taking them apart with record patterns may not.
- **Add another kind of `FFmpegTask` or `FFmpegException`.**
- **Need a newer FFmpeg or Spring Boot.** Today the minimum is FFmpeg 6.1 and Spring Boot 4.0. The Java version only rises with a major version.
- **Change texts, and what FFmpeg gets**: messages, `toString()` unless its Javadoc says what it gives, the exact arguments of a command, and what recipes and HLS packages choose if you don't.

These stay the same as well: the logger names and the MDC key under [Logging](#logging), the properties and the bean names of the starter, `METOPSIS_FFMPEG_HOME`, and that later versions can add to HLS packages of earlier ones.

## Requirements

- Java 25 or newer.
- FFmpeg and ffprobe on the `PATH`, in the folder that `METOPSIS_FFMPEG_HOME` names, or in one you give to `FFmpeg.in(folder)`. Tested with FFmpeg 9.1 on Windows and Linux, and with 6.1.1 on Linux; accepts 6.1 and later.

## Build Metopsis itself

```sh
./mvnw verify
```

Maven does not need to be installed: the wrapper downloads it. On Windows, use `.\mvnw verify`. Tests that need FFmpeg are skipped if it isn't on the `PATH`; add `-Dmetopsis.requireFFmpeg=true` to make them fail instead.

### Release it

1. Set the new version in this file, `docs/content/docs/index.mdx` and `docs/lib/shared.ts`, and push it to `main`.
2. On GitHub, run the workflow **Release** with the version, such as `1.0.0`. It runs all tests, publishes the packages and makes the release. `metopsis-cli` is not part of it.
3. Run the workflow **Publish docs**.
4. Set the next version with `-SNAPSHOT` in every `pom.xml`, also in `metopsis-bom`.

The tag marks the commit on `main`; the version is set only during the build. A published version can't be replaced, so a mistake needs a new version. If the workflow fails after "Publish the packages", delete that version of each package on GitHub before you run it again.

## License

[Apache License 2.0](LICENSE)
