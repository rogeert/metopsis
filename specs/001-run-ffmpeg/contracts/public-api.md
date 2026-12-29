# Public API

Package `com.metopsis.core`. The usage examples in [spec.md](../spec.md) were compiled against these signatures. All values are immutable; methods that change something return a new value.

## Entry point and commands

```java
public final class FFmpeg {
    static FFmpeg find();
    static FFmpeg in(Path folder);
    String version();

    MediaInfo probe(Path file) throws InterruptedException;
    MediaInfo probe(String url) throws InterruptedException;

    RunResult run(FFmpegTask task) throws InterruptedException;
    RunResult run(FFmpegTask task, Consumer<Progress> listener) throws InterruptedException;
    FFmpegRun start(FFmpegTask task);
    FFmpegRun start(FFmpegTask task, Consumer<Progress> listener);
}

public sealed interface FFmpegTask permits FFmpegCommand, HlsPackage {   // HlsPackage: see 004-hls
    FFmpegTask deleteOutputOnFailure();                                  // see 009-job-engine-for-java
}

public final class FFmpegCommand implements FFmpegTask {
    static FFmpegCommand of(Input input, Output output, Output... moreOutputs);
    static FFmpegCommand of(List<Input> inputs, List<Output> outputs);
    static FFmpegCommand raw(String... arguments);          // escape hatch
    FFmpegCommand overwrite();
    List<Path> existingOutputs();                           // what a run would refuse to replace
    FFmpegCommand option(String name, String... values);    // escape hatch, for the whole command
    List<String> arguments();                               // everything after the executable
}

public final class Input {
    static Input of(Path file);
    static Input of(String url);
    Input startAt(Duration time);
    Input duration(Duration duration);
    Input option(String name, String... values);            // escape hatch
}

public final class Output {
    static Output of(Path file);
    static Output of(String url);

    Output videoCodec(VideoCodec codec);
    Output videoEncoder(String ffmpegName);                 // for an encoder that VideoCodec doesn't have
    Output copyVideo();
    Output crf(int quality);                                // constant quality; lower is better
    Output preset(Preset preset);
    Output videoKbps(int kilobitsPerSecond);
    Output pixelFormat(PixelFormat format);

    Output audioCodec(AudioCodec codec);
    Output audioEncoder(String ffmpegName);
    Output copyAudio();
    Output audioKbps(int kilobitsPerSecond);
    Output audioChannels(int channels);
    Output audioSampleRate(int hertz);

    Output subtitleCodec(SubtitleCodec codec);
    Output copySubtitles();

    Output map(StreamType type);                            // all streams of a type, from the first input
    Output mapIfPresent(StreamType type);                   // the same, but having none is fine
    Output map(MediaStream stream);                         // one probed stream, from the first input
    Output map(int input, StreamType type);                 // the same for another input, counted from 0
    Output mapIfPresent(int input, StreamType type);
    Output map(int input, MediaStream stream);

    Output container(Container container);                   // only needed if the file name doesn't tell
    Output duration(Duration duration);
    Output option(String name, String... values);           // escape hatch
}
```

## Recipes

See [spec 007](../../007-recipes/spec.md). `HlsPackage.of(MediaInfo film, Path folder)` is the short form for a whole film.

```java
public final class Recipes {
    static FFmpegCommand audioOnly(MediaInfo film, Path target);
    static FFmpegCommand thumbnail(MediaInfo film, Path target);
    static FFmpegCommand smallThumbnail(MediaInfo film, int maxWidth, Path target);
    static FFmpegCommand thumbnail(MediaInfo film, Duration at, Path target);
    static FFmpegCommand thumbnail(MediaInfo film, Duration at, int maxWidth, Path target);
    static FFmpegCommand thumbnails(MediaInfo film, int count, Path target);
    static FFmpegCommand thumbnails(MediaInfo film, int count, int maxWidth, Path target);
    static List<Path> thumbnailFiles(int count, Path target);
    static FFmpegCommand trim(MediaInfo film, Duration from, Duration to, Path target);
    static FFmpegCommand trim(MediaInfo film, Duration from, Duration to, Path target, VideoEncoder encoder);
    static FFmpegCommand trimFast(MediaInfo film, Duration from, Duration to, Path target);
    static FFmpegCommand join(List<MediaInfo> films, Path target);
    static FFmpegCommand join(List<MediaInfo> films, Path target, VideoEncoder encoder);
}
```

## Runs

```java
public final class FFmpegRun implements AutoCloseable {
    boolean isRunning();
    Optional<Progress> progress();                          // the latest
    RunLog log();                                           // so far; complete at the end
    RunResult await() throws InterruptedException;
    void stop();                                            // asks and returns at once
    void stop(Duration grace);
    void close();                                           // stops and waits
}

public record RunLog(List<String> commandLine, List<LogLine> lines) {}   // toString: ready to show or save

public record LogLine(long number, Instant time, Level level, String text) {
    public enum Level { ERROR, WARNING, INFO }
}

public record Progress(Duration time, OptionalLong frame, OptionalDouble fps, OptionalDouble speed, OptionalLong sizeBytes,
                       Optional<Duration> length) {
    OptionalDouble percent();                               // 0 to 100, an estimate
    Optional<Duration> timeLeft();
}

public record RunResult(Ending ending, Duration elapsed, Optional<Progress> lastProgress, List<String> errors) {
    public enum Ending { COMPLETED, STOPPED, ABORTED }
}
```

An interrupted `await()` only stops waiting: the run goes on until `stop()` or `close()`. An interrupted `run` or `probe` stops its own process first.

## Media info

```java
public record MediaInfo(Input input, String formatName, Optional<Duration> duration, OptionalLong sizeBytes, OptionalLong bitRate, List<MediaStream> streams, List<Chapter> chapters, Map<String, String> tags, Map<String, String> properties, String rawJson) {
    boolean mayBe(Container container);
    List<VideoStream> videoStreams();
    List<AudioStream> audioStreams();
    List<SubtitleStream> subtitleStreams();
}

public sealed interface MediaStream permits VideoStream, AudioStream, SubtitleStream, OtherStream {
    int index();
    Optional<String> codecName();                           // FFmpeg's own text
    Set<Disposition> dispositions();
    Map<String, String> tags();
    default Optional<String> language();
    default boolean isDefault();
    Map<String, String> properties();                       // everything else ffprobe said, by its own names
}

public record VideoStream(int index, Optional<String> codecName, int width, int height, Rotation rotation, OptionalDouble frameRate, Optional<String> pixelFormatName, OptionalLong bitRate, Set<Disposition> dispositions, Map<String, String> tags, Map<String, String> properties) implements MediaStream {
    boolean hasCodec(VideoCodec codec);
    boolean hasPixelFormat(PixelFormat format);
    boolean isCoverArt();
}

public record AudioStream(int index, Optional<String> codecName, int sampleRate, int channels, Optional<String> channelLayout, OptionalLong bitRate, Set<Disposition> dispositions, Map<String, String> tags, Map<String, String> properties) implements MediaStream {
    boolean hasCodec(AudioCodec codec);
}

public record SubtitleStream(int index, Optional<String> codecName, Set<Disposition> dispositions, Map<String, String> tags, Map<String, String> properties) implements MediaStream {
    boolean hasCodec(SubtitleCodec codec);
}

public record OtherStream(int index, Optional<String> codecName, Optional<StreamType> type, Set<Disposition> dispositions, Map<String, String> tags, Map<String, String> properties) implements MediaStream {
}

public record Chapter(Duration start, Duration end, Optional<String> title) {
}
```

## Enums

```java
public enum VideoCodec { H264, H265, AV1, VP9, VP8, MPEG2, PRORES }

public enum AudioCodec { AAC, MP3, OPUS, VORBIS, FLAC, ALAC, AC3, EAC3 }

public enum SubtitleCodec { SUBRIP, ASS, WEBVTT, MOV_TEXT, DVD, PGS }

public enum Container { MP4, MOV, MATROSKA, WEBM, MPEG_TS, MP3, FLAC, WAV, OGG }

public enum PixelFormat { YUV420P, YUV422P, YUV444P, YUV420P10, YUV422P10, YUV444P10, NV12, P010 }

public enum Preset { ULTRAFAST, SUPERFAST, VERYFAST, FASTER, FAST, MEDIUM, SLOW, SLOWER, VERYSLOW }

public enum StreamType { VIDEO, AUDIO, SUBTITLE, DATA, ATTACHMENT }

public enum Rotation { NONE, CLOCKWISE_90, HALF_TURN, CLOCKWISE_270, OTHER }

public enum Disposition { DEFAULT, DUB, ORIGINAL, COMMENT, LYRICS, KARAOKE, FORCED, HEARING_IMPAIRED, VISUAL_IMPAIRED, CLEAN_EFFECTS, ATTACHED_PIC, TIMED_THUMBNAILS, NON_DIEGETIC, CAPTIONS, DESCRIPTIONS, METADATA, DEPENDENT, STILL_IMAGE, MULTILAYER }
```

## Exceptions

```java
public sealed class FFmpegException extends RuntimeException permits FFmpegUnavailableException, FFmpegFailedException {
}

public final class FFmpegUnavailableException extends FFmpegException {
}

public final class FFmpegFailedException extends FFmpegException {
    OptionalInt exitCode();
    List<String> errors();
    List<String> commandLine();
}
```

A setting that doesn't fit, such as `crf` on MPEG-2, is a mistake in the calling code, so `FFmpegCommand.of` throws Java's own `IllegalArgumentException`. Checks that depend on another setting happen there, not in the methods of `Output`, so the order of the calls never matters.

A run throws `IllegalArgumentException` for an argument that Windows can't pass on (see [research.md](../research.md)), and `IllegalStateException` if the JVM is shutting down. Both also hold for `probe`.

`await()` called from inside a progress listener throws `IllegalStateException`, because it would wait for itself.

## Exact arguments

The conversion example gives this list:

```text
-hide_banner -nostats -loglevel level+info -progress pipe:1 -y
-i file:movie.mkv
-c:v libx264 -crf 23 -c:a aac file:movie.mp4
```

The raw example gives:

```text
-hide_banner -nostats -loglevel level+info -progress pipe:1 -n
-i movie.mkv -vf scale=1280:-2 -c:a copy small.mkv
```

`probe(Path.of("movie.mkv"))` runs ffprobe with:

```text
-hide_banner -loglevel level+error -print_format json -show_format -show_streams -show_chapters
-i file:movie.mkv
```

`probe(String)` gives the same list with the text as it is, without `file:`.

`map(StreamType.SUBTITLE)` gives `-map 0:s`, and the run fails if there are no subtitles. `mapIfPresent(StreamType.SUBTITLE)` gives `-map 0:s?`, which accepts that. An output with only `mapIfPresent` is rejected: if nothing matched, FFmpeg would silently pick streams by itself. `map(stream)` gives the exact stream, such as `-map 0:2`, and fails if it isn't there. The stream must come from the input it is used with; Metopsis can't check that.

`Path` values get the `file:` prefix, so names with `-` or `:` are never read as an option or a protocol. Strings are passed on as they are, except that an output must not start with `-`.

Typed settings always come out in the order of the table in [data-model.md](../data-model.md), whatever the order of the calls. Maps keep the order in which they were added, because that is the order of the streams in the output. Options added with `option(...)` follow, then the file.

An output with settings of every kind:

```text
-map 0:v -map 0:a -map 0:s? -c:v libx264 -crf 20 -preset slow -pix_fmt yuv420p
-c:a aac -b:a 192k -ac 2 -ar 48000 -c:s mov_text -f mp4 -t 1.5 -movflags +faststart file:full.mp4
```

An AV1 output:

```text
-c:v libaom-av1 -crf 30 -b:v 0 -cpu-used 6 file:movie.mkv
```

Two inputs, two outputs and an option for the whole command:

```text
-hide_banner -nostats -loglevel level+info -progress pipe:1 -n -filter_threads 2
-ss 90 -t 10.25 -i file:movie.mkv -i file:music.flac
-map 0:v -c:v copy file:video.mkv
-map 1:a -c:a libopus -b:a 96k file:music.ogg
```
