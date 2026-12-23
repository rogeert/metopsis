# Metopsis

An FFmpeg library that is easy to add to any Java project, plus a command-line service to run and watch jobs.

> **Status:** foundation only. The modules build, but contain no features yet.

## Modules

| Module | What it is |
| --- | --- |
| `metopsis-bom` | Aligned versions of the library modules. |
| `metopsis-core` | Typed wrapper for `ffmpeg` and `ffprobe`. |
| `metopsis-engine` | Job engine on top of core: start, stop and check jobs. |
| `metopsis-cli` | Background service with a menu, on top of engine. |

## Requirements

- Java 25 or newer
- FFmpeg and ffprobe, once the first features land

Maven does not need to be installed: the wrapper downloads it.

## Build

```sh
./mvnw verify
```

On Windows, use `.\mvnw verify`.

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
    <artifactId>metopsis-core</artifactId>
  </dependency>
</dependencies>
```
