# Feature Specification: Picture Size, Frame Rate and Arguments

**Feature**: `011-picture-size-and-arguments`

**Created**: 2026-12-24

**Status**: Built. The showcase needs it to describe a job in detail and to show its command.

## How it looks

```java
FFmpegCommand command = FFmpegCommand.of(
        Input.of(Path.of("movie.mkv")),
        Output.of(Path.of("small.mp4"))
                .videoCodec(VideoCodec.H264)
                .maxPictureSize(1280, 720)
                .frameRate(25));

List<String> arguments = command.arguments();   // nothing is started
```

## Rules

- `maxPictureSize` makes the picture smaller if it doesn't fit in the box, and never larger. It keeps the shape. The box is turned for an upright film. Width and height become even, and pixels square. This gives the same size as an HLS package does.
- FFmpeg takes only one video filter. So `maxPictureSize` with `-vf`, `-filter:v`, `-/filter:v` or `-s` as own options is refused, and the message says what to do.
- `frameRate` repeats pictures or leaves them out. The speed and the sound stay.
- Neither fits a copied video.
- `arguments()` is on every `FFmpegTask`, so also on `HlsPackage`. It is exact and can have logins in it. The warning about HDR now comes at the start of a package, not when its arguments are asked for.

## Decisions

By the reviewer, on 2026-12-24.

| Question | Decision | Why |
| --- | --- | --- |
| Width, height, or a box? | A box. | One number needs a second method, and an exact size distorts films. |
| Who works out the size? | FFmpeg, in the filter. | A command knows nothing about its input. |
| `-r` or the filter `fps`? | `-r`. | It goes with any filter of the caller. |
