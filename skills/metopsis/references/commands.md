# Commands, filters and recipes

All types are in `com.metopsis.core`. The examples use:

```java
FFmpeg ffmpeg = FFmpeg.find();
MediaInfo info = ffmpeg.probe(Path.of("input.mp4"));
```

## Contents

- [Media information](#media-information)
- [Input](#input)
- [Output](#output)
- [Selecting streams](#selecting-streams)
- [Filters](#filters)
- [Recipes](#recipes)
- [Graphics cards](#graphics-cards)
- [Running and stopping](#running-and-stopping)
- [Existing and unfinished files](#existing-and-unfinished-files)

## Media information

```java
info.input();            // the Input that was probed; keep the Path yourself if you need it
info.duration();         // Optional<Duration>
info.videoStreams();     // List<VideoStream>: width(), height(), rotation(), frameRate(), isCoverArt()
info.audioStreams();     // List<AudioStream>: channels(), sampleRate(), language()
info.subtitleStreams();  // List<SubtitleStream>: language(), isConvertible()
info.chapters();
info.tags();             // Map<String, String>
```

`width()` and `height()` are those of the stored picture: with a `rotation()` of 90 or 270 degrees, they are swapped on the screen. They are 0 if unknown.

`info.videoStreams()` also has the cover picture of a music file; `isCoverArt()` tells. `hasCodec(VideoCodec.H264)` compares a codec without its name. `probe` also takes a URL as a `String`.

## Input

```java
Input.of(Path.of("input.mp4"))
        .startAt(Duration.ofSeconds(30))
        .duration(Duration.ofSeconds(10));
```

Use `Path` for files and `String` for URLs.

## Output

The format follows from the file extension. `container(Container)` sets it for other names.

| Methods | Description |
| --- | --- |
| `videoCodec(VideoCodec)` | `H264`, `H265`, `AV1`, `VP9`, `VP8`, `MPEG2`, `PRORES` |
| `videoEncoder(...)` | An encoder from `graphicsCardOrProcessor`, or FFmpeg's name of one, such as `"libsvtav1"`. With a name, `crf`, `preset` and `maxVideoKbps` don't work: use `.option("-crf", "30")` |
| `copyVideo()`, `copyAudio()`, `copySubtitles()` | Copy without encoding |
| `crf(int)` | Constant quality, lower is better: 0 to 51 for H.264 and H.265, 0 to 63 for VP9 and AV1; 1 to 51 on a graphics card |
| `preset(Preset)` | `ULTRAFAST` to `VERYSLOW`, for H.264 and H.265 |
| `videoKbps(int)` | Average bitrate, instead of `crf` |
| `maxVideoKbps(int)` | Highest bitrate, together with `crf`; for H.264 and H.265, and AV1 on a graphics card |
| `pixelFormat(PixelFormat)` | `YUV420P` plays everywhere |
| `maxPictureSize(int, int)` | The longest and the shortest side, in any order: an upright video in 1280 and 720 gets at most 720 x 1280. Keeps the shape and never enlarges |
| `frameRate(double)` | Constant frame rate |
| `audioCodec(AudioCodec)` | `AAC`, `MP3`, `OPUS`, `VORBIS`, `FLAC`, `ALAC`, `AC3`, `EAC3` |
| `audioKbps(int)`, `audioChannels(int)`, `audioSampleRate(int)` | Audio settings |
| `subtitleCodec(SubtitleCodec)` | `MOV_TEXT` for MP4, `SUBRIP` or `ASS` for MKV, `WEBVTT` for WebM |
| `duration(Duration)` | Stops writing after this much |
| `option(String, String...)` | Any other option of the output |

For a file that should play everywhere, use H.264, `YUV420P` and AAC in `.mp4`. For playback that starts before the download ends, add `.option("-movflags", "+faststart")`.

Encoding settings can't be combined with `copyVideo()` or `copyAudio()`, and `crf` can't be combined with `videoKbps`.

```java
FFmpegCommand compress = FFmpegCommand.of(
        Input.of(Path.of("input.mp4")),
        Output.of(Path.of("compressed.mp4"))
                .videoCodec(VideoCodec.H265)
                .crf(28)
                .preset(Preset.SLOW)
                .maxPictureSize(1280, 720)
                .audioCodec(AudioCodec.AAC)
                .audioKbps(128));
```

Several outputs in one run read the input only once:

```java
FFmpegCommand both = FFmpegCommand.of(
        Input.of(Path.of("input.mp4")),
        Output.of(Path.of("both.mp4")).videoCodec(VideoCodec.H264).audioCodec(AudioCodec.AAC),
        Output.of(Path.of("both.mp3")).option("-vn").audioCodec(AudioCodec.MP3));
```

`command.arguments()` returns FFmpeg's arguments without running anything, which is useful in tests.

## Selecting streams

Without a map, FFmpeg takes one video, one audio and, if the format allows, one subtitle stream. As soon as one `map` is there, only the mapped streams are in the output.

```java
FFmpegCommand allTracks = FFmpegCommand.of(
        Input.of(Path.of("input.mp4")),
        Output.of(Path.of("all-tracks.mkv"))
                .map(StreamType.VIDEO)
                .mapIfPresent(StreamType.AUDIO)
                .mapIfPresent(StreamType.SUBTITLE)
                .copyVideo()
                .copyAudio()
                .subtitleCodec(SubtitleCodec.SUBRIP));
```

`map` fails if there is no such stream; `mapIfPresent` doesn't. `map(info.audioStreams().get(1))` takes one stream. With several inputs, the first argument is the input, counted from 0:

```java
FFmpegCommand newSound = FFmpegCommand.of(
        List.of(Input.of(Path.of("input.mp4")), Input.of(Path.of("music.mp3"))),
        List.of(Output.of(Path.of("new-sound.mp4"))
                .map(0, StreamType.VIDEO)
                .map(1, StreamType.AUDIO)
                .copyVideo()
                .audioCodec(AudioCodec.AAC)
                .option("-shortest")));
```

## Filters

Filters need an encoded video, and are applied in the order of the calls:

```java
FFmpegCommand filtered = FFmpegCommand.of(
        Input.of(Path.of("input.mp4")),
        Output.of(Path.of("filtered.mp4"))
                .videoCodec(VideoCodec.H264)
                .videoFilter(VideoFilter.letterbox(1280, 720))
                .videoFilter(VideoFilter.logo(Path.of("logo.png"), Corner.TOP_RIGHT, 20))
                .copyAudio());
```

| Filter | Description |
| --- | --- |
| `maxSize(width, height)` | As `maxPictureSize`. To limit only the width, use `of("scale='min(640,2*trunc(iw/2))':-2")` |
| `letterbox(width, height)` | Exact size, with black bars |
| `stretch(width, height)` | Exact size, changes the shape |
| `crop(width, height)`, `crop(width, height, left, top)` | The middle, or a part counted from the upper left corner |
| `turn(Rotation)`, `mirror()` | `CLOCKWISE_90`, `CLOCKWISE_180`, `CLOCKWISE_270`. Not needed for phone videos, which FFmpeg turns itself |
| `deinterlace()` | For old TV recordings and DVDs |
| `denoise(FilterStrength)`, `sharpen(FilterStrength)` | `LIGHT`, `MEDIUM`, `STRONG` |
| `brightness(double)` | -1 to 1; 0 changes nothing |
| `contrast(double)`, `saturation(double)` | 0 to 2 and 0 to 3; 1 changes nothing |
| `fadeIn(length)`, `fadeOut(start, length)` | From and to black |
| `logo(Path, Corner, distance)` | Puts an image on the video |
| `burnIn(Path)`, `burnIn(Path, track)` | Text subtitles from a file, or from a track of a video |
| `hdrToSdr(VideoStream)` | Converts HDR; other videos stay as they are |
| `of(String)` | Any other FFmpeg filter |

Don't combine `videoFilter` with `-vf` or `-s` in `option`.

Audio filters work the same way. They need an encoded sound, and don't go together with `-af`:

```java
FFmpegCommand evenSound = FFmpegCommand.of(
        Input.of(Path.of("input.mp4")),
        Output.of(Path.of("even-sound.mp4"))
                .copyVideo()
                .audioCodec(AudioCodec.AAC)
                .audioFilter(AudioFilter.normalizeLoudness())
                .audioFilter(AudioFilter.fadeIn(Duration.ofSeconds(1))));
```

| Filter | Description |
| --- | --- |
| `normalizeLoudness()`, `normalizeLoudness(double)` | To -16 LUFS, common for speech and web video, or to another value from -70 to -5 |
| `volume(double)` | By decibels, -60 to 60; 0 changes nothing |
| `fadeIn(length)`, `fadeOut(start, length)` | From and to silence |
| `of(String)` | Any other FFmpeg filter |

## Recipes

A recipe returns an `FFmpegCommand`, so `overwrite()`, `ffmpeg.run` and jobs work as usual.

```java
Recipes.audioOnly(info, Path.of("audio.mp3"));
Recipes.thumbnail(info, Path.of("thumbnail.jpg"));                            // at 10 % of the duration
Recipes.thumbnail(info, Duration.ofSeconds(3), Path.of("at-3s.jpg"));
Recipes.thumbnail(info, Duration.ofSeconds(3), 320, Path.of("small-3s.jpg")); // at most 320 pixels wide
Recipes.smallThumbnail(info, 320, Path.of("small.jpg"));                      // at 10 %, at most 320 pixels wide
Recipes.thumbnails(info, 12, Path.of("scene.jpg"));                           // scene-01.jpg to scene-12.jpg
Recipes.thumbnailFiles(12, Path.of("scene.jpg"));                             // the names of these files
Recipes.trim(info, Duration.ofSeconds(1), Duration.ofSeconds(4), Path.of("clip.mp4"));
Recipes.trimFast(info, Duration.ofSeconds(1), Duration.ofSeconds(4), Path.of("fast-clip.mp4"));
Recipes.join(List.of(info, info), Path.of("joined.mp4"));
```

- The two times of `trim` and `trimFast` are start and end, not start and length.
- `trim` encodes and is exact. `trimFast` copies, and starts at the key frame before the given time.
- `thumbnails` makes 1 to 20 pictures.
- `join` takes 2 to 50 videos of any format and always encodes. The first one sets the picture size.
- `audioOnly` writes `.m4a`, `.mp3`, `.opus`, `.flac` or `.wav`; thumbnails are `.jpg`, `.png` or `.webp`; `trim` and `join` write `.mp4`, `.m4v`, `.mov` or `.mkv`.

## Graphics cards

```java
VideoEncoder encoder = ffmpeg.graphicsCardOrProcessor(VideoCodec.H264);

FFmpegCommand onCard = FFmpegCommand.of(
        Input.of(Path.of("input.mp4")),
        Output.of(Path.of("on-card.mp4"))
                .videoEncoder(encoder)
                .crf(23)
                .pixelFormat(PixelFormat.YUV420P)
                .audioCodec(AudioCodec.AAC));
```

It uses NVIDIA, AMD or Apple hardware if it works, and the processor otherwise. It encodes one picture to find out, so ask once and keep the answer. `graphicsCard(codec)` fails instead of using the processor. `Recipes.trim`, `Recipes.join` and `HlsPackage.videoEncoder` take the same encoder. AMD hasn't been tested, and Apple only on a virtual Mac.

## Running and stopping

`ffmpeg.run` waits. `ffmpeg.start` runs in the background, for example to record a live stream until something happens:

```java
try (FFmpegRun run = ffmpeg.start(compress, progress -> System.out.println(progress.time()))) {
    Thread.sleep(Duration.ofSeconds(1));
    run.stop();                          // FFmpeg finishes the file

    RunResult result = run.await();
    result.ending();                     // COMPLETED, STOPPED (playable) or ABORTED (may be unusable)
}
```

To record for a fixed time, use `Output.duration` instead.

## Existing and unfinished files

- `overwrite()` replaces existing outputs.
- `deleteOutputOnFailure()` deletes what a failed run has begun. It has no effect together with `overwrite()`.
- Formats that name their own files, such as `-f dash` and `-f segment`, aren't protected. Give them an empty folder.
