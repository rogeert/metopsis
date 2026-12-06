---
paths:
  - "metopsis-core/**"
  - "metopsis-media/**"
  - "metopsis-jobs/src/main/java/com/metopsis/jobs/task/**"
  - "metopsis-it/**"
---

# FFmpeg rules

These come from bugs found while building this project. Each one is covered by a test; keep it that way.

- **Option position matters**: an option applies to the next `-i` or output. Put it on the
  `Input`/`Output` it belongs to, never in a free-floating list.
- **Overwrite**: always `-y` or `-n`. Without either, FFmpeg asks on stdin, and the process hangs
  because stdin is a pipe we keep open (for `q`).
- **Exit code 0 lies**: since 6.1, FFmpeg exits 0 on some refusals (e.g. `-n` + existing output)
  after logging `[fatal] … Exiting.` `ProcessExecution` turns any fatal/panic line into `Failed`.
- **Log parsing** needs `-loglevel level+<lvl>`, which puts `[level]` prefixes on stderr lines.
  `GlobalOptions` always renders it; raw-argument runs add it unless a log level is given.
- **Progress**: `-nostats -progress pipe:1`, key/value blocks ending in `progress=continue|end`.
  `out_time_us`/`bitrate`/`speed` can be `N/A`, and `speed` can have leading spaces.
- **Stopping**: write `q` to stdin (output gets finalized, MP4 `moov` written), then SIGTERM, then
  kill the process tree. Never `Process.destroy()` first.
- **Drain both pipes** continuously (virtual threads) or FFmpeg blocks on a full pipe. Listener
  code runs on those threads: never let it block or throw through.
- **Filtergraph escaping** has two in-process levels: values `\ ' :`, then the description
  `\ ' [ ] , ;`. Use `Filter.arg`, which does both; `rawArg` only skips level 1.
- **Stream specifiers**: `-map` takes `file:type:index`; per-stream options take `type:index` of the
  *output* (`-c:v:0`, `-b:v:1`). `StreamSpecifier` enforces the difference.
- **Zero-copy GPU**: with `-hwaccel_output_format cuda|vaapi|qsv`, every filter until the encoder
  must be a hardware filter (`scale_cuda`, `scale_vaapi`, …) and there must be no `-pix_fmt`.
  The hardware decoder has no software fallback in that mode.
- **HLS**: force key frames on segment boundaries with `-force_key_frames expr:gte(t,n_forced*SEG)`
  (works for VFR) plus `-forced-idr 1` on encoders that have it. Several streams in one HLS output
  (`var_stream_map`) rename the fMP4 init to `init_N.mp4` and break with an absolute `%v` init path,
  so the planner writes one HLS output per stream (one process, split filter). HEVC in fMP4 needs `-tag:v hvc1` for Apple players.
- **Probing**: `-print_format json -show_format -show_streams -show_chapters`. Matroska keeps stream
  durations in a `DURATION` tag (sexagesimal). Many numbers arrive as strings; `N/A` means absent.
- Check option names against the installed build before trusting memory:
  `ffmpeg -hide_banner -h encoder=h264_nvenc`, `-h filter=scale_cuda`, `-h muxer=hls`.
