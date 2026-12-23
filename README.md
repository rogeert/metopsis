# Metopsis

An FFmpeg library that is easy to add to any Java project, plus a command-line service to run and watch jobs.

> **Status:** `metopsis-core` can find FFmpeg, read media files, and run FFmpeg with progress and a clean stop, and make HLS packages for streaming. `metopsis-engine` runs many commands as jobs. `metopsis-cli` is a menu and commands for scripts, with a service that works in the background.

## Modules

| Module | What it is |
| --- | --- |
| `metopsis-bom` | Aligned versions of the library modules. |
| `metopsis-core` | Typed wrapper for `ffmpeg` and `ffprobe`. |
| `metopsis-engine` | Job engine on top of core: start, stop and check jobs. |
| `metopsis-cli` | Background service with a menu, on top of engine. |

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

### Streaming

Websites and phones play films as HLS: a folder with the film in several sizes, cut into short pieces.

```java
Path film = Path.of("movie.mkv");
HlsPackage hls = HlsPackage.of(film, ffmpeg.probe(film), Path.of("movie-stream"));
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

## The menu

```powershell
.\mvnw package -DskipTests
.\metopsis-cli\target\metopsis\metopsis.cmd
```

The folder `metopsis-cli/target/metopsis` is the whole program. Copy it anywhere, and add it to the `PATH` to call it `metopsis`. On Linux and macOS, use `sh metopsis` in the same folder.

Pick a file, pick a goal, and the job runs. The jobs go on when the menu is closed, because a service in the background does the work; it starts by itself. It can only be used by you, and keeps its files in `.metopsis` in your home folder, or in the folder that `METOPSIS_HOME` names.

The list of jobs survives the end of the service and a restart of the PC. When Metopsis starts again, jobs that were waiting go on. A job that was running is shown as interrupted, and only runs again if you say so. If you stop the service yourself, waiting jobs are cancelled. The list holds the names, addresses and FFmpeg options of the jobs as you gave them, also passwords in them, in a folder that only you can open. `metopsis clear` takes finished jobs off it; a damaged list that was put aside, `jobs-damaged.dat`, you delete yourself.

For scripts there are commands: `metopsis start in.mkv out.mp4 --wait`, `metopsis start in.mkv folder --hls`, `metopsis start in.mkv out.mp4 --graphics-card`, `metopsis list`, `metopsis status 7`, `metopsis stop 7`, `metopsis clear`, `metopsis service stop`. `metopsis --help` tells more. In the menu, `G` on the list of goals switches to the graphics card.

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
    <artifactId>metopsis-engine</artifactId> <!-- or only metopsis-core -->
  </dependency>
</dependencies>
```
