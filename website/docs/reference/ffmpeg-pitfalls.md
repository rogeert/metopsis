---
sidebar_position: 1
title: FFmpeg pitfalls
---

# FFmpeg pitfalls

These are the problems Metopsis already handles for you. Keep them in mind when you use raw arguments
(`FFmpegTask` with an argument list, or the `ffmpeg` task type).

| Pitfall | What happens | What Metopsis does |
|---|---|---|
| No `-y` or `-n` | FFmpeg asks "Overwrite? [y/N]" on stdin and waits forever | The model always renders one of the two; raw arguments get `-n` added |
| Exit code 0 on failure | Some refusals (for example `-n` with an output that exists) log `fatal` and exit 0 | Any fatal log line makes the result `Failed` |
| Killing FFmpeg | The output file is left without its index or trailer: unplayable | `q` on stdin first (FFmpeg finalizes), then SIGTERM, then a tree kill |
| Implicit stream selection | FFmpeg picks "the best" video and audio stream, and may drop the others | Streams are always mapped explicitly; `asOptional()` for streams that may be missing |
| `-pix_fmt` on a GPU pipeline | It forces frames back to system memory and breaks zero-copy, or fails | Hardware profiles own the pixel formats; never add `-pix_fmt` to their outputs |
| Filter escaping | Commas, colons and quotes in expressions need two levels of escaping | `Filters` and `FilterChain` escape for you |
| Shell quoting | File names with spaces, quotes or `$` break or inject | No shell is ever used: arguments go straight to the process |
| Progress parsing | stderr's status line changes between versions | `-progress pipe:1`, structured key/value output |
| JPEG from limited-range YUV | FFmpeg 8's `mjpeg` refuses: "Non full-range YUV is non-standard" | Use `.png` for still images |
| Segment boundaries | Renditions with different key frames don't switch cleanly | The packager forces key frames on segment boundaries |
| Concurrent master writes | Two jobs adding tracks overwrite each other's master | Updates are merged under an in-JVM lock and an OS file lock, then written atomically |

## Version-dependent behaviour

Metopsis is verified against **FFmpeg 8.0**. Options and messages change between major versions, so when
you build your own commands, check with the installed binary rather than from memory:

```bash
ffmpeg -hide_banner -h encoder=h264_nvenc
ffmpeg -hide_banner -h muxer=hls
ffmpeg -hide_banner -h filter=scale
```
