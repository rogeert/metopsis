# Metopsis

An FFmpeg library that is easy to add to any Java project, plus a command-line service to run and watch jobs.

> **Status:** `metopsis-core` can find FFmpeg, read media files, and run FFmpeg with progress and a clean stop. `metopsis-engine` runs many commands as jobs. `metopsis-cli` is a menu and commands for scripts, with a service that works in the background.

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

Metopsis only ends processes that it can prove it started. If you point it at a wrapper script with another name than the program behind it, stopping by force ends the script but not that program.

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

For scripts there are commands: `metopsis start in.mkv out.mp4 --wait`, `metopsis list`, `metopsis status 7`, `metopsis stop 7`, `metopsis service stop`. `metopsis --help` tells more.

## Requirements

- Java 25 or newer
- FFmpeg and ffprobe on the `PATH`, or in a folder you name. Tested with FFmpeg 9.1, accepts 6.1 and later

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
