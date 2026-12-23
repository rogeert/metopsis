# Metopsis

An FFmpeg library that is easy to add to any Java project, plus a command-line service to run and watch jobs.

> **Status:** `metopsis-core` can find FFmpeg, read media files, run FFmpeg with progress and a clean stop, make HLS packages for streaming, and has ready-made recipes for sound, pictures, parts and joined films. `metopsis-engine` runs many commands as jobs. `metopsis-cli` is a menu and commands for scripts, with a service that works in the background. `metopsis-spring-boot-starter` adds the library to a Spring Boot application.

## Modules

| Module | What it is |
| --- | --- |
| `metopsis-bom` | Aligned versions of the library modules. |
| `metopsis-core` | Typed wrapper for `ffmpeg` and `ffprobe`. |
| `metopsis-engine` | Job engine on top of core: start, stop and check jobs. |
| `metopsis-cli` | Background service with a menu, on top of engine. |
| `metopsis-spring-boot-starter` | FFmpeg and the engine as beans, on top of engine. |

## Example

```java
FFmpeg ffmpeg = FFmpeg.find();

MediaInfo movie = ffmpeg.probe(Path.of("movie.mkv"));
System.out.println(movie.duration());

ffmpeg.run(FFmpegCommand.of(
        Input.of(Path.of("movie.mkv")),
        Output.of(Path.of("movie.mp4")).videoCodec(VideoCodec.H264).crf(23).audioCodec(AudioCodec.AAC)));
```

`ffmpeg.run(command, listener)` also reports progress. `ffmpeg.start(command)` runs in the background and can be stopped; use it in try-with-resources.

Metopsis replaces no output that exists unless you call `overwrite()` (in the CLI: `--replace`). That includes numbered names such as `s-%03d.png`. Not protected are files that FFmpeg names itself, such as the segments of `-f hls` and `-f dash`, the targets of `-f tee`, names with `-strftime`, logs, and files that appear while FFmpeg runs. Use a folder of its own for these. Replacing deletes nothing: higher numbers of a longer earlier run stay.

Metopsis only ends processes that it can prove it started. If you point it at a wrapper script with another name than the program behind it, stopping by force ends the script but not that program.

### Ready-made recipes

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
- Parts and joined films have no subtitles and chapters. HDR films can look pale.

### Streaming

Websites and phones play films as HLS: a folder with the film in several sizes, cut into short pieces.

```java
MediaInfo film = ffmpeg.probe(Path.of("movie.mkv"));
HlsPackage hls = HlsPackage.of(film, Path.of("movie-stream"));
ffmpeg.run(hls);
// Give players movie-stream/master.m3u8
```

All audio tracks and text subtitles come along. Sizes, segment length, format and speed can be chosen. The engine takes a package like any command.

### On the graphics card

A graphics card encodes much faster than the processor, usually into a larger file. Ask once, and use the answer everywhere:

```java
VideoEncoder encoder = ffmpeg.graphicsCardOrProcessor(VideoCodec.H264);
System.out.println(encoder.usesGraphicsCard() ? "Graphics card" : "Processor");

ffmpeg.run(FFmpegCommand.of(
        Input.of(film),
        Output.of(target).videoEncoder(encoder).crf(23).pixelFormat(PixelFormat.YUV420P)));
```

`HlsPackage` has `videoEncoder(encoder)` too. `ffmpeg.graphicsCard(codec)` throws if the card can't be used, and says why. Metopsis can use NVIDIA cards, for H.264, H.265 and AV1. It was tried on one card, with FFmpeg 9.1 on Windows.

### Many jobs

`metopsis-engine` runs a few commands at once and lets the others wait for their turn:

```java
try (JobEngine engine = JobEngine.create(FFmpeg.find())) {
    Job job = engine.submit("Holiday film", command);
    JobSnapshot end = job.await();
    System.out.println(end.name() + ": " + end.state());   // Holiday film: COMPLETED
}
```

`await()` returns for every ending, also for a failure, so look at the state. `engine.snapshots()` lists the jobs, `engine.find(id)` gets one to stop it, and `engine.addListener(...)` reports every change. Closing the engine stops its jobs. Jobs live in memory only.

### In Spring Boot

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

- Without FFmpeg, the application doesn't start and says what to do. For tests on such a computer, set `metopsis.enabled=false` or replace the `FFmpeg` bean with a mock.
- An application without a web server ends when its `main` does, and its jobs with it. Wait for them with `await()`, or set `spring.main.keep-alive=true`.
- An `FFmpeg` or `JobEngine` bean of your own replaces that of the starter.
- When the application ends, jobs are stopped. That usually takes a moment, but can take about 25 seconds; allow for it, for example with `terminationGracePeriodSeconds` in Kubernetes.
- Listeners hear of jobs that are submitted once the application has started, not of earlier ones, such as from `@PostConstruct`.
- For Spring events, one line is enough: `@Bean JobListener jobEvents(ApplicationEventPublisher events) { return events::publishEvent; }`
- Works with Spring Boot 4.0 to 4.2.

## The menu

```powershell
.\mvnw package -DskipTests
.\metopsis-cli\target\metopsis\metopsis.cmd
```

The folder `metopsis-cli/target/metopsis` is the whole program. Copy it anywhere, and add it to the `PATH` to call it `metopsis`. On Linux and macOS, use `sh metopsis` in the same folder.

Pick a file, pick a goal, and the job runs. The jobs go on when the menu is closed, because a service in the background does the work; it starts by itself. It can only be used by you, and keeps its files in `.metopsis` in your home folder, or in the folder that `METOPSIS_HOME` names.

The list of jobs survives the end of the service and a restart of the PC. When Metopsis starts again, jobs that were waiting go on. A job that was running is shown as interrupted, and only runs again if you say so. If you stop the service yourself, waiting jobs are cancelled. The list holds the names, addresses and FFmpeg options of the jobs as you gave them, also passwords in them, in a folder that only you can open. An older Metopsis can't read the list of a newer one, says so and leaves it alone. `metopsis clear` takes finished jobs off it; a damaged list that was put aside, `jobs-damaged.dat`, you delete yourself.

The commands for scripts do the same:

```sh
metopsis start holiday.mkv holiday.mp4 --wait
metopsis start holiday.mkv holiday-stream --hls
metopsis audio holiday.mp4 holiday.mp3
metopsis thumbnail holiday.mp4 holiday.jpg --at 1:30
metopsis thumbnail holiday.mp4 holiday.jpg --count 12
metopsis trim holiday.mp4 beach.mp4 --from 2:00 --to 5:00
metopsis join beach.mp4 party.mp4 --output all.mp4
```

`--graphics-card` works with `start`, `trim` and `join`. Then there are `metopsis list`, `metopsis status 7`, `metopsis stop 7`, `metopsis clear`, `metopsis service stop`. `metopsis --help` tells more. In the menu, `G` on the list of goals switches to the graphics card.

## Requirements

- Java 25 or newer. `UnsupportedClassVersionError` or `Unrecognized option` at the start means that an older Java was found: set `JAVA_HOME` to Java 25, which goes before the `PATH`
- FFmpeg and ffprobe on the `PATH`, or in a folder you name. Tested with FFmpeg 9.1 on Windows and Linux, and with 6.1.1 on Linux; accepts 6.1 and later

Maven does not need to be installed: the wrapper downloads it.

## Build

```sh
./mvnw verify
```

On Windows, use `.\mvnw verify`. Tests that need FFmpeg are skipped if it isn't on the `PATH`; add `-Dmetopsis.requireFFmpeg=true` to make them fail instead.

## Use it in a project

Nothing is published yet. Run `./mvnw install` first, then import the BOM and pick a module:

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>com.metopsis</groupId>
      <artifactId>metopsis-bom</artifactId>
      <version>0.1.0-SNAPSHOT</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>com.metopsis</groupId>
    <artifactId>metopsis-engine</artifactId> <!-- or only metopsis-core, or metopsis-spring-boot-starter -->
  </dependency>
</dependencies>
```
