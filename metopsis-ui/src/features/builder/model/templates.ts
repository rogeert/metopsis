/**
 * Starting points for a job file. Each is a complete, valid file with comments that explain the
 * choices: the comments stay when the forms edit it.
 */

export interface Template {
  id: string;
  title: string;
  hint: string;
  text: string;
}

const HEADER = "apiVersion: metopsis/v1\nkind: JobBatch\n";

export const TEMPLATES: readonly Template[] = [
  {
    id: "hls-movie",
    title: "Movie to HLS",
    hint: "One film: adaptive ladder, every audio language, subtitles",
    text: `${HEADER}group: my-movie

vars:
  in: /media/in
  out: /media/hls

jobs:
  - id: movie
    name: My movie (HLS)
    timeout: 6h                    # a feature film on CPU
    task:
      type: hls
      input: \${in}/movie.mkv
      output: \${out}/my-movie       # master.m3u8, video/720p/, audio/it/, sub/it/
      ladder: standard             # 1080p, 720p, 480p, 360p (never upscaled)
      codec: h264                  # plays everywhere
      hardware: cpu
      segmentDuration: 6s
      audio:
        languages: [ita, eng]      # kept in the source's order; its default track stays the default
        bitrate: 128
      subtitles: true              # text subtitles as WebVTT; bitmap ones are skipped
`,
  },
  {
    id: "hls-gpu",
    title: "Movie to HLS on an NVIDIA GPU",
    hint: "NVENC, frames stay on the GPU; needs an nvenc pool",
    text: `${HEADER}group: my-movie

vars:
  in: /media/in
  out: /media/hls

jobs:
  - id: movie
    name: My movie (HLS, GPU)
    timeout: 2h
    pool: nvenc                    # the server must configure this pool (metopsis.engine.pools.nvenc)
    task:
      type: hls
      input: \${in}/movie.mkv
      output: \${out}/my-movie
      ladder: [1080p, 720p]
      codec: h264
      hardware: nvenc              # decode, scale and encode on the GPU
      audio:
        languages: [ita, eng]
`,
  },
  {
    id: "episode",
    title: "Episode with thumbnails",
    hint: "HLS and seek thumbnails, the thumbnails after the stream",
    text: `${HEADER}group: show-s01e01

vars:
  in: /media/in/show
  out: /media/hls/show/s01/e01

defaults:
  timeout: 2h
  retry: 2                         # total attempts

jobs:
  - id: stream
    task:
      type: hls
      input: \${in}/s01e01.mkv
      output: \${out}
      ladder: [1080p, 720p, 480p]

  - id: thumbnails
    dependsOn: [stream]            # runs once the stream is done
    task:
      type: thumbnails
      input: \${in}/s01e01.mkv
      output: \${out}/thumbnails
      every: 10s
      width: 320
`,
  },
  {
    id: "ffmpeg",
    title: "FFmpeg command",
    hint: "Any arguments, run as a monitored job",
    text: `${HEADER}group: clips

vars:
  out: /media/out

jobs:
  - id: clip
    task:
      type: ffmpeg
      # the arguments after "ffmpeg"; -y or -n is required (FFmpeg would wait for an answer)
      args: [-f, lavfi, -i, "testsrc2=size=1280x720:rate=25:duration=10",
             -c:v, libx264, -preset, veryfast, -y, "\${out}/clip.mp4"]
      createDirectories: ["\${out}"]
      mediaDuration: 10s           # for the progress bar
`,
  },
];

export const EMPTY = `${HEADER}jobs: []
`;
