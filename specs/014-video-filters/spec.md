# Feature Specification: Typed Video Filters

**Feature**: `014-video-filters`

**Created**: 2026-12-24

**Status**: Asked for by the owner. Built.

**Input**: Owner: "I want typed video filters".

An `Output` could only make the picture smaller. Everything else needed `-vf` and FFmpeg's own language, where file names are hard to write. Now there is `Output.videoFilter(VideoFilter)`:

```java
Output.of(Path.of("small.mp4"))
        .videoCodec(VideoCodec.H264)
        .videoFilter(VideoFilter.deinterlace())
        .videoFilter(VideoFilter.maxSize(1280, 720))
        .videoFilter(VideoFilter.logo(Path.of("logo.png"), Corner.TOP_RIGHT, 20));
```

| Goal | Filters |
| --- | --- |
| Size | `maxSize`, `stretch`, `letterbox`, `crop` |
| Direction | `turn`, `mirror` |
| Repair | `deinterlace`, `denoise`, `sharpen` |
| Look | `brightness`, `contrast`, `saturation`, `fadeIn`, `fadeOut`, `hdrToSdr` |
| Add something | `logo`, `burnIn` (subtitles) |
| Anything else | `of(String)` |

## Rules

- Filters run in the order of the calls. `maxPictureSize` is one of them, so a second call no longer replaces the first; both apply.
- They can't be used with `-vf`, `-filter:v` or `-s` in `option(...)`, or with a copied video. The message says so.
- Values outside of what FFmpeg takes, and odd sizes, are refused before FFmpeg starts.
- File names may have any character, also those that mean something to FFmpeg. With FFmpeg 6.1, a logo can't be called like a series of pictures, such as `logo%03d.png`.
- `hdrToSdr` needs the probed film, because FFmpeg 9.1 doesn't pass on what only the file says about its colours. For other films it does nothing. If a film can't be converted, the log has a warning.

The CLI converts HDR films with it now, when it makes H.264.

## Known limits

- `brightness`, `contrast` and `saturation` give 8 bits. FFmpeg's `eq` has no more.
- With FFmpeg 6.1, the colours of a logo are slightly off on HD films (by 5 of 255). With 9.1 they are right.
- `burnIn` counts from the start of the result, so subtitles are late after `Input.startAt`.

## Decisions

| Question | Decision | Why |
| --- | --- | --- |
| One class with methods, or a class for each filter? | One. | One name to find everything, and nobody needs to read a filter back. |
| Filters for sound, and graphs with several inputs? | No. | Not asked for. `option(...)` and `FFmpegCommand.raw` can do them. |
| Filters in recipes and HLS packages? | Not now. | They choose their filters themselves. |
