# Spring Boot

The starter supports Spring Boot 4.0 to 4.2. With the repository and the BOM from the installation, add:

```xml
<dependency>
  <groupId>io.github.rogeert</groupId>
  <artifactId>metopsis-spring-boot-starter</artifactId>
</dependency>
```

It provides one `FFmpeg` and one `JobEngine` bean. Inject them; don't create or close them yourself. FFmpeg must be installed where the application runs, also in its Docker image, or the application doesn't start.

## Usage

```java
@RestController
class ConversionController {

    private final FFmpeg ffmpeg;
    private final JobEngine engine;

    ConversionController(FFmpeg ffmpeg, JobEngine engine) {
        this.ffmpeg = ffmpeg;
        this.engine = engine;
    }

    @PostMapping("/videos/{id}/audio")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void extractAudio(@PathVariable long id) throws InterruptedException {
        MediaInfo info = ffmpeg.probe(Path.of("videos", id + ".mp4"));

        engine.submit(JobRequest.of("Audio of video " + id, Recipes.audioOnly(info, Path.of("audio", id + ".mp3")))
                .withKey(new JobKey("audio-" + id)));
    }

    @GetMapping("/videos/{id}/audio")
    JobState audioState(@PathVariable long id) {
        return engine.find(new JobKey("audio-" + id))
                .map(job -> job.snapshot().state())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
```

- Submit and return; don't wait for the job in a request.
- Never build a `Path`, a URL for `Input.of(String)`, an option or a filter from user input without checking it. FFmpeg opens local files and internal addresses too.
- `submit` throws an `IllegalArgumentException` while a job with the same key hasn't ended. Answer with 409.
- Return your own type to clients, not `JobSnapshot` as JSON.

## Listeners

`JobListener` beans are registered automatically when the application has started:

```java
@Component
class JobLog implements JobListener {

    private static final Logger log = LoggerFactory.getLogger(JobLog.class);

    @Override
    public void changed(JobSnapshot job) {
        if (job.state().isFinished()) {
            log.info("{} ended as {}", job.name(), job.state());
        }
    }
}
```

They miss jobs that are submitted earlier, such as in `@PostConstruct`. Submit jobs at the start in an `ApplicationRunner` or on `ApplicationReadyEvent`. The listener runs on a thread of its own, without the transaction or security context of the request.

## Properties

| Property | Default | Description |
| --- | --- | --- |
| `metopsis.enabled` | `true` | Turns the auto-configuration on |
| `metopsis.ffmpeg.home` | the `PATH` | The folder of FFmpeg |
| `metopsis.engine.max-running` | `2` | How many jobs run at once |
| `metopsis.engine.max-on-graphics-card` | none | A limit of its own for jobs with `withGraphicsCard(true)` |
| `metopsis.engine.kept-finished` | `100` | How many finished jobs `find` and `snapshots` still know |

An own `FFmpeg` or `JobEngine` bean replaces that of the starter.

## Health and metrics

With `spring-boot-starter-actuator`, both are there without configuration:

- Health component `metopsis`: FFmpeg version, running and queued jobs. Down only when the engine is closed. `management.health.metopsis.enabled=false` turns it off.
- Gauge `metopsis.jobs` with the tag `state` (`queued`, `running`).
- Counter `metopsis.jobs.finished` and timer `metopsis.jobs.duration` with the tag `state` (`completed`, `stopped`, `aborted`, `cancelled`, `failed`).

## Tests

Without FFmpeg, mock the `FFmpeg` bean with `@MockitoBean` (Mockito 5 or later), or set `metopsis.enabled=false`, which removes both beans. To check a command without running it, compare `command.arguments()`.

## Shutdown

Jobs are stopped before other beans are destroyed, which can take about 35 seconds. Give containers more time than that, with `stop_grace_period` in Docker Compose or `terminationGracePeriodSeconds` in Kubernetes. An application without a web server ends after `main` and stops its jobs: call `await()`, or set `spring.main.keep-alive=true`.
