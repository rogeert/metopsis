# Spec 020: Version 1.1

**Status**: draft; the open design questions are below

The owner asked for all fixes and all features of the todo list from December 2026. This spec records what changes and why. Where an older spec says something else, this one counts.

## Open design questions

For the reviewer to settle. The options have no order of preference.

**Q1. What happens to a stop while FFmpeg is being started?** The engine will start FFmpeg on the job's own thread, not under its lock, so there is now a moment (usually tens of milliseconds, seconds for a large HLS folder that is cleared) in which a job has its turn but FFmpeg doesn't run yet.
- a: The job stays `QUEUED` until the start has returned. Then it becomes `RUNNING` and is stopped at once, or `CANCELLED` if the start failed. `close` waits for it.
- b: It becomes `CANCELLED` at once, like a job whose source works. If FFmpeg then starts, it is stopped in the background, and `close` waits for it.

**Q2. Percent and time left.** Today a caller keeps the length of each job and calls `progress.percentOf(length)`.
- a: In core. `FFmpegTask` knows its length: `HlsPackage` and `Recipes` by themselves, other commands by `FFmpegCommand.length(Duration)`. `Progress` gets a component for the whole length, and the methods `percent()` (`OptionalDouble`) and `timeLeft()` (`Optional<Duration>`).
- b: In the engine. `JobRequest.withLength(Duration)`, and `JobSnapshot.percent()` and `timeLeft()`.
- Also: should a command whose only input came from `MediaInfo.input()`, without start, duration or options, know its length by itself?

**Q3. Audio filters.** A final class `AudioFilter` like `VideoFilter`, for `Output.audioFilter(AudioFilter)`: `normalizeLoudness()` (to -16 LUFS, the usual loudness on the web), `normalizeLoudness(double lufs)`, `volume(double decibels)`, `fadeIn(length)`, `fadeOut(start, length)`, `of(String)`.
- a: Loudness in one pass (`loudnorm` with its dynamic mode, then `aresample=48000`, because it gives 192 kHz).
- b: Also exact, in two passes: a measuring run first, whose result goes into the filter.

**Q4. Preview pictures for a seek bar.** Players such as Video.js, Shaka and JW take sheets of small pictures and a WebVTT file with `sheet.jpg#xywh=...`.
- a: A new `FFmpegTask`, `SeekBarPreviews.of(film, folder)`, with `interval` and `maxWidth`. The run writes the sheets and then the WebVTT file, like an HLS package.
- b: `Recipes.seekBarPictures(film, target)` for the sheets, and a second method that returns the WebVTT text, which the caller writes.
- c: A setting of `HlsPackage`.
- Also: read only key frames (many times faster, but a picture can be some seconds off), or every frame?

**Q5. HLS in H.265 or AV1.** `HlsPackage.videoEncoder(...)` would accept encoders for `H265` and `AV1`. All sizes get the same codec. Both need `HlsSegmentFormat.FMP4`; with `MPEG_TS` the run is refused. Measured: H.265 has right segments and `CODECS` with FFmpeg 6.1, 7.1, 8.1 and 9.1. AV1 has both right with 8.1 and 9.1. With 6.1 and 7.1, FFmpeg gives no `CODECS`, and with 6.1 libsvtav1 ignores forced key frames.
- a: Metopsis reads the codec of AV1 from `init.mp4` itself, and also sets the distance of key frames, so that it works with every version.
- b: AV1 in HLS needs FFmpeg 8 or newer, and is refused with older ones.
- Also: which quality and limits? Today they are CRF 23 and the table in spec 004 for H.264.

**Q6. HLS without encoding the video.**
- a: `HlsPackage.copyVideo()`: one picture size, that of the film. The settings for sizes, encoder and preset have no effect. Segments are cut at the key frames of the film, so they can be longer than asked for. A film that doesn't fit (codec, 8 bits, HDR, rotation) is refused with the reason.
- b: `HlsPackage.copyVideoIfPossible()`: as a, but a film that doesn't fit is encoded as usual.
- c: The film's own size is copied, and smaller sizes are encoded next to it, with key frames where the film has them.

**Q7. A limit of its own for jobs on the graphics card.** `EngineSettings.withMaxOnGraphicsCard(int)`. Without it, all is as before. With it, jobs on the card count only against that limit, and the others only against `maxRunning`. How does the engine know which jobs use the card?
- a: Core tells it: `FFmpegTask.usesGraphicsCard()`. For a job with a `TaskSource`, the caller says it with `JobRequest.onGraphicsCard()`.
- b: Only the caller says it, for every job: `JobRequest.onGraphicsCard()`.

**Q8. Spring Boot.** Two optional dependencies of the starter, approved by the owner: `spring-boot-health` and `micrometer-core`. Health: `UP` with the version of FFmpeg and the numbers of jobs that run and wait; `DOWN` once the engine is closed. Metrics: a gauge `metopsis.jobs` by state (`queued`, `running`) and a timer `metopsis.jobs.finished` by end state. Is that the right set, and are the names right?

**Q9. A static set in `HlsFolderLock`.** `HELD` has the folders that this process writes to. Java's own check for two locks in one process doesn't see a file that was deleted and made again, and closing a second channel to the file lets go of the POSIX lock of the first. The constitution says "no mutable static state". Is the exception right, or is there another way? (The code is in `metopsis-core/src/main/java/com/metopsis/core/HlsFolderLock.java`.)
