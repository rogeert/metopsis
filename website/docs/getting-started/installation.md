---
sidebar_position: 1
title: Installation
---

# Installation

## Requirements

- **JDK 25** or later. The libraries use records, sealed types, pattern-matching `switch` and virtual
  threads throughout.
- **Maven 3.9+**, to build the modules.
- **FFmpeg 8.0** or later, with `ffmpeg` and `ffprobe` **in the same directory**, so both come from one
  installation. `FFmpegBinary.requireVersion(FFmpegBinary.MINIMUM_SUPPORTED)` fails fast on an older build.
- **An SLF4J 2 backend** of your choice (Logback, Log4j 2, `slf4j-simple`…). The libraries use only the API.

## Get the modules

### From GitHub Packages

Released versions of `metopsis-core`, `metopsis-engine` and `metopsis-bom` are published to the GitHub
repository's Maven registry by the manual **Release core and engine** workflow. GitHub Packages requires
authentication even for reading. Use a personal access token with the `read:packages` scope:

```xml title="~/.m2/settings.xml"
<settings>
  <servers>
    <server>
      <id>github-metopsis</id>
      <username>YOUR_GITHUB_USER</username>
      <password>${env.GITHUB_PACKAGES_TOKEN}</password>
    </server>
  </servers>
</settings>
```

```xml title="pom.xml"
<repositories>
  <repository>
    <id>github-metopsis</id>
    <url>https://maven.pkg.github.com/rogeert/metopsis</url>
  </repository>
</repositories>
```

Then use the released version (for example `0.2.0`) in the BOM import below.

### From a checkout

To use the current code, install the modules into your local Maven repository, or deploy them to your
company's repository:

```bash
git clone <metopsis repository> && cd metopsis
mvn -pl metopsis-bom,metopsis-core,metopsis-engine -am install -DskipTests
```

Leave out `-DskipTests` to run the unit tests too. The integration tests (`*IT`) need FFmpeg, and skip
themselves when it is missing.

## Add the dependencies

Import the BOM, so that core and engine always have matching versions:

```xml title="pom.xml"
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
  <!-- the job engine; brings metopsis-core with it -->
  <dependency>
    <groupId>com.metopsis</groupId>
    <artifactId>metopsis-engine</artifactId>
  </dependency>
  <!-- a logging backend: the libraries use only the SLF4J API -->
  <dependency>
    <groupId>ch.qos.logback</groupId>
    <artifactId>logback-classic</artifactId>
    <version><!-- your version --></version>
    <scope>runtime</scope>
  </dependency>
</dependencies>
```

If you only need FFmpeg commands, probing and packaging, depend on `metopsis-core` alone. Its only
dependency is the SLF4J API.

With Gradle (Kotlin DSL), add `mavenLocal()` to `repositories`, then:

```kotlin title="build.gradle.kts"
dependencies {
    implementation(platform("com.metopsis:metopsis-bom:0.1.0-SNAPSHOT"))
    implementation("com.metopsis:metopsis-engine")
    runtimeOnly("ch.qos.logback:logback-classic:<version>")
}
```

The libraries have no `module-info`, so use them on the class path. Packages named `…internal…` are not
API, even though they are visible.

## Where FFmpeg is found

`FFmpegBinary.locate()` looks in this order:

1. the system property `-Dmetopsis.ffmpeg.home=/opt/ffmpeg-8`;
2. the environment variable `METOPSIS_FFMPEG_HOME`;
3. the `PATH`.

To be explicit instead, use `FFmpegBinary.inDirectory(path)` or `FFmpegBinary.of(ffmpegPath, ffprobePath)`.

```java
FFmpegBinary binary = FFmpegBinary.locate().requireVersion(FFmpegBinary.MINIMUM_SUPPORTED);
System.out.println(binary.version());
binary.capabilities();   // the encoders, filters and hardware accelerations of this build
```

## Logging

| Logger | What it logs |
|---|---|
| `com.metopsis.*` | Lifecycle: process start, stop escalation, exit (DEBUG, INFO, WARN) |
| `com.metopsis.ffmpeg` | FFmpeg's own stderr, **one level below FFmpeg's** (error → WARN, warning → INFO, info → DEBUG). Failures are reported through `ExecutionResult`, and FFmpeg logs recoverable decoding glitches at error level, hence the shift |
| `com.metopsis.engine`, `com.metopsis.engine.task.ffmpeg` | The engine's lifecycle, and the FFmpeg command line of each job |
