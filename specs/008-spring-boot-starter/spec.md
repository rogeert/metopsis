# Feature Specification: Spring Boot Starter

**Feature**: `008-spring-boot-starter`

**Created**: 2026-12-24

**Status**: Decided by the reviewer on 2026-12-24, built, to be reviewed by the owner

**Input**: Owner: "I want you to create another module spring boot starter following best practices for spring boot starter". This adds a fifth module, `metopsis-spring-boot-starter`, to the build and to the BOM.

## How it looks

```xml
<dependency>
  <groupId>io.github.rogeert</groupId>
  <artifactId>metopsis-spring-boot-starter</artifactId>
</dependency>
```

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

```properties
# All optional
metopsis.enabled=true
metopsis.ffmpeg.home=/opt/ffmpeg
metopsis.engine.max-running=2
metopsis.engine.kept-finished=100
```

Without FFmpeg, the application doesn't start:

```text
***************************
APPLICATION FAILED TO START
***************************

Description:

(the message of core's FFmpegUnavailableException)

Action:

Install FFmpeg and put it on the PATH, or set the property metopsis.ffmpeg.home to the folder that holds ffmpeg and ffprobe.
To start without FFmpeg, set metopsis.enabled=false. Then there are no FFmpeg and JobEngine beans, so nothing may inject them.
```

## Requirements

- **FR-001**: One dependency and no code give an `FFmpeg` and a `JobEngine` to inject.
- **FR-002**: Each bean backs off if the application has its own. An own `FFmpeg` is used by the engine. A blank `metopsis.ffmpeg.home` counts as not set.
- **FR-003**: `metopsis.enabled=false` switches everything off, also without FFmpeg. Only `true` and `false` are meant: Spring Boot takes any other value as `false`.
- **FR-004**: Settings are typed and described in the metadata for editors. The defaults are equal to those of the engine; a test compares them. A number the engine refuses stops the start with a message that names the property.
- **FR-005**: When the context closes, the engine's jobs are stopped as `JobEngine.close()` does and no FFmpeg of the engine is left. Listeners get the last changes while the beans they use are alive. If the start fails, no FFmpeg of the engine is left either.
- **FR-006**: Every `JobListener` bean is told about jobs without a call to `addListener`, also if it has the engine injected. One that was already added is not added again.
- **FR-007**: Without FFmpeg the start fails with the text above. An `FFmpeg` that the application makes itself gets no such advice, because the properties don't change it.
- **FR-008**: Core and engine don't change and know nothing of Spring. The build allows the starter only the engine and `spring-boot-starter` as compile dependencies, and since 1.1 two optional ones for health and metrics.
- **FR-009**: The auto-configuration is found only through the `AutoConfiguration.imports` file and scans no packages. The failure analyzer is registered in `META-INF/spring.factories`, the only place where Spring Boot looks for it.
- **FR-010**: Works with Spring Boot 4.0 to 4.2.

## Decisions

The reviewer ruled on 2026-12-24, after trying a prototype with Spring Boot 4.0.0 and 4.2.0. The owner can overrule each one.

1. **Every `JobListener` bean is added to the engine; there are no Spring events.** Each listener keeps a thread of its own. Events would put all receivers on one. An application that wants them needs one line.
2. **The engine is closed in the lifecycle, before any bean is destroyed.** As a destroy method only, a listener got the last changes after its database was closed. Listeners are added in `start()`, because one that has the engine injected would otherwise be a circular reference. After a plain `context.stop()` the engine only stops its jobs, so that the context can start again. It isn't paused with test contexts. The destroy method stays, for a start that fails.
3. **The phase is 4096 below the default**: up before the web server, and stopped after it. Thread pools of Spring stop later. A request that waits for a job holds up the end of the web server until that one's limit.
4. **No time limit for the end.** On SIGTERM and Ctrl+C, core stops FFmpeg by itself, whatever Spring waits for. A limit would destroy beans while jobs still use them.
5. **An engine of the application gets listeners and an orderly end too**, or an application would lose both without a word. With several engines and no primary one, nothing is attached. The engine of a parent context is left alone.
6. **No health indicator.** *Replaced by decision 8 of spec 020.* It could never honestly be down: FFmpeg is checked at the start, a full queue is normal, and a failed job usually means a bad input.
7. **The start fails without FFmpeg.** That is a mistake in the deployment, and the start is the cheapest moment to find it.
8. **Compiled against Spring Boot 4.0.0**, so that no newer API slips in, and tested with 4.2.1 too. Applications bring their own version. Free support for 4.0 ends on 2026-12-31; it stays the oldest as long as that costs nothing.
9. **Spring Boot's versions are imported only in the starter's POM.** `-Xlint:-processing` is set there only, because the processor for the metadata makes the compiler warn about every other annotation. `spring-boot-autoconfigure-processor` is left out: it speeds up the start when there are many auto-configurations, and this is one.
10. **Only `MetopsisAutoConfiguration` is public**, for `exclude`, `before` and `after`. Bean names start with `metopsis`, because an application may well have a bean of another type called `ffmpeg`.

Core names its environment variable in a message only if it reads it itself. With the starter, Spring reads `METOPSIS_FFMPEG_HOME` as `metopsis.ffmpeg.home`, so the text above names the property.

## Left out on purpose

- Metrics (added by spec 020), and beans for the recipes or the graphics card: recipes are static, and the card depends on the codec.
- Storing jobs in a database, REST endpoints and uploads: every application has its own.
