# Data Model

Field types are in [contracts/public-api.md](contracts/public-api.md). This file has the rules behind them.

## Command

- `Input` and `Output` hold their options in the order they were added, then the file or URL.
- `FFmpegCommand` needs at least one input and one output; `raw` needs at least one argument.
- An option name starts with `-`.
- Checked at once, in the method that is called: null values, option names, numbers below their minimum, rejected option names, and everything in `raw(...)`. Checked by `FFmpegCommand.of`: everything that depends on another setting, such as the upper limit of `crf`, and the target of an output.
- Rejected, with a message that names the alternative: `-y`, `-n`, `-progress`, `-loglevel`, `-v`, `-stats`, `-nostats`, `-nostdin`, `-stdin`, `-i` in `option(...)`, the target `-`, and every target that starts with `pipe:`. Option names are compared up to the first `:`, as FFmpeg does, so `-loglevel:x` is rejected too. A target `-` is allowed for an output whose last `-f` is `null`, because nothing is written. In `raw(...)` it must follow `-f null` directly.
- In `raw(...)` every argument is compared with that list, because Metopsis can't tell names from values there. In `option(...)` only the name is compared.
- A name in `option(...)` belongs to the caller: Metopsis checks only the rejected list above.
- Calling the same setting twice keeps the last value. `videoCodec`, `videoEncoder` and `copyVideo` replace each other, and so do the audio and subtitle ones. Other settings stay, so `crf` followed by `copyVideo` is rejected as a setting for a copied stream.
- `subtitleCodec` rejects `DVD` and `PGS` at once: use `copySubtitles()`.
- An output given as text must not start with `-`, or FFmpeg would read it as an option. A `Path` may.
- Numbers and durations must be above 0. `crf`, `startAt` and an input's number start at 0.
- Two commands with the same arguments are equal.

## Codecs and settings

| `VideoCodec` | Encoder | Name in ffprobe | `crf` | `preset` |
| --- | --- | --- | --- | --- |
| `H264` | `libx264` | `h264` | 0 to 51 | yes |
| `H265` | `libx265` | `hevc` | 0 to 51 | yes |
| `AV1` | `libaom-av1` | `av1` | 0 to 63 | no |
| `VP9` | `libvpx-vp9` | `vp9` | 0 to 63 | no |
| `VP8` | `libvpx` | `vp8` | no | no |
| `MPEG2` | `mpeg2video` | `mpeg2video` | no | no |
| `PRORES` | `prores_ks` | `prores` | no | no |

| `AudioCodec` | Encoder | Name in ffprobe |
| --- | --- | --- |
| `AAC` | `aac` | `aac` |
| `MP3` | `libmp3lame` | `mp3` |
| `OPUS` | `libopus` | `opus` |
| `VORBIS` | `libvorbis` | `vorbis` |
| `FLAC` | `flac` | `flac` |
| `ALAC` | `alac` | `alac` |
| `AC3` | `ac3` | `ac3` |
| `EAC3` | `eac3` | `eac3` |

| `SubtitleCodec` | Encoder | Name in ffprobe |
| --- | --- | --- |
| `SUBRIP` | `srt` | `subrip` |
| `ASS` | `ass` | `ass` |
| `WEBVTT` | `webvtt` | `webvtt` |
| `MOV_TEXT` | `mov_text` | `mov_text` |
| `DVD` | none: copy only | `dvd_subtitle` |
| `PGS` | none: copy only | `hdmv_pgs_subtitle` |

Rules, checked by `FFmpegCommand.of`:

- `crf` and `preset` need a `videoCodec` that supports them, and `crf` must be in its range. With `videoEncoder` or no codec, they are rejected: use `option(...)`.
- `AV1` always gets `-cpu-used 6`, because libaom's default speed is far below real time.
- `crf` and `videoKbps` exclude each other. For VP9 and AV1, `crf` also gives `-b:v 0`, which older versions need for constant quality.
- A map must use an input that the command has.
- An output with `mapIfPresent` needs at least one `map` as well.
- A copied stream takes no quality, bitrate, pixel format, channel or sample rate setting.
- `audioKbps` is rejected for `FLAC` and `ALAC`, which are lossless.

## From methods to arguments

In this order, each only when it is set.

| `Input` | Arguments |
| --- | --- |
| `startAt` | `-ss 90` |
| `duration` | `-t 10.25` |
| `option` | the name, then its values |
| the file or URL | `-i file:movie.mkv` |

| `Output` | Arguments |
| --- | --- |
| `map`, `mapIfPresent` | `-map 0:a`, `-map 0:a?`; a probed stream: `-map 0:2` |
| `videoCodec`, `videoEncoder`, `copyVideo` | `-c:v libx264`, `-c:v h264_nvenc`, `-c:v copy` |
| `crf` | `-crf 23`; for VP9 and AV1 also `-b:v 0` |
| `videoKbps` | `-b:v 2500k` |
| `preset` | `-preset slow`; for AV1 `-cpu-used 6`, always |
| `pixelFormat` | `-pix_fmt yuv420p` |
| `audioCodec`, `audioEncoder`, `copyAudio` | `-c:a aac`, `-c:a libfdk_aac`, `-c:a copy` |
| `audioKbps` | `-b:a 192k` |
| `audioChannels` | `-ac 2` |
| `audioSampleRate` | `-ar 48000` |
| `subtitleCodec`, `copySubtitles` | `-c:s mov_text`, `-c:s copy` |
| `container` | `-f mp4` |
| `duration` | `-t 1.5` |
| `option` | the name, then its values |
| the file or URL | `file:movie.mp4` |

- A duration is written in seconds, with up to six decimals and no trailing zeros: `90`, `90.5`, `0.000001`. Anything finer is cut off.
- `FFmpegCommand.option(...)` comes after `-y` or `-n`, before the first input. It is meant for global options, such as `-filter_complex`; FFmpeg reads any other option there as one for the first input.
- On a `raw(...)` command, `overwrite()` and `option(...)` work the same way, and the raw arguments follow.

| Enum | FFmpeg names |
| --- | --- |
| `Container` | `mp4`, `mov`, `matroska`, `webm`, `mpegts`, `mp3`, `flac`, `wav`, `ogg` |
| `PixelFormat` | `yuv420p`, `yuv422p`, `yuv444p`, `yuv420p10le`, `yuv422p10le`, `yuv444p10le`, `nv12`, `p010le` |
| `Preset` | the constant in lower case |
| `StreamType` | `v`, `a`, `s`, `d`, `t` in a map; `video`, `audio`, `subtitle`, `data`, `attachment` in ffprobe |

## Run

```text
RUNNING ── exit 0 ──────────────────────────────► COMPLETED
   │ └──── other exit code, or refused ─────────► FFmpegFailedException
   └─ stop() ─ exit 0 ──────────────────────────► STOPPED   (output is finished properly)
             └ killed, or any other end ────────► ABORTED   (output may be unusable)
```

- On Linux and macOS, FFmpeg that ends at the terminate step usually finishes its file, but gives exit code 255. That is `ABORTED` on purpose: Metopsis can't be sure the file is good.

- The first of "ended" and "stop" wins: stopping a run that has ended changes nothing.
- `errors` holds the last 50 lines that FFmpeg logged at error level or worse.
- `await()` can be called any number of times, from any thread, and gives the same outcome.

## Media info

| Field | Source in ffprobe's JSON | Rule |
| --- | --- | --- |
| `duration`, `bitRate`, `sizeBytes` | `format` | Empty when missing or `N/A`. |
| `width`, `height`, `sampleRate`, `channels` | stream | As stored, before rotation. 0 is how ffprobe itself says "unknown". |
| `properties` | `format`, stream | Every plain value of the container or stream that has no typed field, such as `profile` or `color_transfer`. |
| `rotation` | `side_data_list` | FFmpeg counts counterclockwise, so -90 is `CLOCKWISE_90`. Missing is `NONE`; an angle that isn't a quarter turn is `OTHER`. |
| `hasCodec`, `hasPixelFormat` | `codec_name`, `pix_fmt` | Compares FFmpeg's text with the enum. |
| `mayBe` | `format_name` | ffprobe reports a family, such as `matroska,webm`, so this says "may be", not "is". |
| `frameRate` | `avg_frame_rate`, then `r_frame_rate` | `0/0` is empty, and so is that of cover art, which is one still picture. Both raw values stay in `properties`. |
| `dispositions` | `disposition` | Those whose value is 1. Unknown names are left out, and stay in `rawJson`. |
| `language` | tag `language` | Any letter case; `und` is empty. |
| `isCoverArt` | disposition `attached_pic` | Cover art is a video stream for FFmpeg. |
| chapter times | `start_time`, `end_time` | Seconds as text, read exactly. |

## Progress

| Field | Source | Rule |
| --- | --- | --- |
| `time` | `out_time_us` | The last time reported. Until there is one, no `Progress` is created. |
| `frame`, `fps` | the same names | Empty for audio only. |
| `sizeBytes`, `speed` | `total_size`, `speed` | Empty when `N/A`. |

`length` is what the command expects to write, if it is known; `percent()` and `timeLeft()` use it. Both are estimates. A finished run often ends just below 100, because the container's length and the last written time differ slightly; `run` returning is what says it is done. With `startAt` or `duration`, pass the length of the part to `expectedLength`, not that of the file. A length of zero or less is rejected. `percentOf` is deprecated since 1.1.

## Unknown streams

A stream of a type this version doesn't know becomes an `OtherStream`, so new FFmpeg versions don't break probing. The type's name stays in its `properties` as `codec_type`.
