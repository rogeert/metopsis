# Feature Specification: Encoding on the graphics card

**Feature**: `005-graphics-card`

**Created**: 2026-12-23

**Status**: Built, and accepted by the owner on 2026-12-23. More cards: `017-apple-and-amd`

**Input**: The piece after HLS, started on 2026-12-23 after the owner accepted HLS and said yes to "Next I'd add encoding on the graphics card. Shall I start with that?". Graphics cards have a part that only encodes video. It is much faster than the processor and leaves the processor free, but needs a larger file for the same quality.

## Usage

**Use the graphics card if possible**

```java
FFmpeg ffmpeg = FFmpeg.find();
VideoEncoder encoder = ffmpeg.graphicsCardOrProcessor(VideoCodec.H264);
System.out.println(encoder.usesGraphicsCard() ? "Graphics card" : "Processor");

ffmpeg.run(FFmpegCommand.of(
        Input.of(film),
        Output.of(target).videoEncoder(encoder).crf(23).pixelFormat(PixelFormat.YUV420P)));
```

The question takes about 0.2 seconds, because it encodes one picture to find out. Ask once and keep the answer. The rest of the code is the same for both.

**Demand it**

```java
VideoEncoder card = ffmpeg.graphicsCard(VideoCodec.H265);   // throws if no card can do it, and says why
Output output = Output.of(target).videoEncoder(card).crf(25).preset(Preset.SLOW);
```

**Streaming**

```java
HlsPackage hls = HlsPackage.of(film, ffmpeg.probe(film), folder)
        .videoEncoder(ffmpeg.graphicsCardOrProcessor(VideoCodec.H264));
engine.submit("Holiday film for the website", hls);
```

**In the CLI**

```text
metopsis start film.mkv film.mp4 --graphics-card
metopsis start film.mkv film-stream --hls --graphics-card
```

In the menu, `G` on the list of goals switches to the graphics card, and "Choose myself" has a row for it.

## Rules

**The encoder**

- `VideoEncoder` is an immutable value that only `FFmpeg` makes. `toString()` is FFmpeg's name for it, such as `h264_nvenc`.
- On the processor, `videoEncoder(encoder)` gives exactly the arguments of `videoCodec(codec)`. The last call of `videoCodec`, `videoEncoder` or `copyVideo` wins.
- The card can encode H.264, H.265 and AV1. For the other codecs, `graphicsCardOrProcessor` gives the processor without starting FFmpeg, and `graphicsCard` throws `IllegalArgumentException`.

**Finding out**

- Each call encodes one black picture of 256 x 256 with the real settings, for at most 10 seconds. Nothing is stored in `FFmpeg`. Who never asks never waits.
- An interrupt and an FFmpeg that can't be started are thrown on; they never count as "no card". When the answer is the processor, the log has the reason at INFO.
- A good answer is no promise: a card can be busy later, and size and pixel format aren't checked.

**Quality and speed on the card**

- `crf(N)` becomes `-rc vbr -cq N -b:v 0`, and `videoKbps(N)` becomes `-rc vbr -b:v Nk`. With neither, the quality is 23 for H.264, 28 for H.265 and 35 for AV1, because FFmpeg would otherwise give the card only about 2 Mbit/s.
- The same number gives a similar picture, not the same one, and usually a larger file. The card also keeps to the highest bitrate of the level it picks, about 19 Mbit/s for 1080p in H.264 and 11.5 in H.265, so a grainy film can get less quality than asked for. `option("-maxrate", ...)` raises that.
- `crf(0)` is refused on the card. It is lossless on the processor, but means "automatic" there. The highest is 51, also for AV1, because FFmpeg 6.1 accepts no more there.
- Presets are translated. AV1 has none, on neither encoder.

| ULTRAFAST | SUPERFAST | VERYFAST | FASTER | FAST | MEDIUM | SLOW | SLOWER | VERYSLOW |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| p1 | p1 | p2 | p2 | p3 | p4 | p5 | p6 | p7 |

- Pixel formats aren't changed. A film with 10 bits needs `pixelFormat(YUV420P)` for H.264.

**When the card fails**

- The run fails, also in the engine and the CLI. Nothing starts again on the processor by itself.
- FFmpeg logs the cause first and about eight errors that follow from it, so the message begins with the cause.
- The message says what to do if the card takes no more encodes, if the picture is too small, and if the card can't encode this video.

**HLS**

- All sizes use the same encoder, which must be for H.264. If the card refuses one of them, the run fails.
- Each size gets `-forced-idr 1`, without which segments become too long, and no `-sc_threshold`, which the card doesn't have. The rate limits stay.
- Every size is one encode on the card.

**CLI**

- The processor is the default. "Graphics card" is a demand, checked when the job is added; without a usable card it is refused. The menu says in one line whether there is no card, the card is busy or this FFmpeg can't use it. The command also shows what FFmpeg said, and the log of the service has everything.
- It is offered for H.264, H.265 and streaming. The job details say "on the graphics card".
- The choice isn't remembered for the next job, but "run again" keeps it.

## What was tried

On the owner's PC: Core i7-13700K, GeForce RTX 4070 Ti with driver 621.47, FFmpeg 9.1, generated clips.

**Which encoders work.** `ffmpeg -encoders` lists all of these. Only encoding a picture shows which work. One black picture of 256 x 256 takes this long, start of FFmpeg included; libx264 takes 0.08 s:

| Encoder | Here | Time |
| --- | --- | --- |
| `h264_nvenc`, `hevc_nvenc`, `av1_nvenc` (NVIDIA) | work | 0.2 to 0.3 s |
| `h264_qsv`, `hevc_qsv`, `av1_qsv` (Intel Quick Sync) | fail: "Error creating a MFX session" | 0.13 s |
| `h264_amf`, `hevc_amf`, `av1_amf` (AMD) | fail: "amfrt64.dll failed to open" | 0.09 s |
| `h264_mf` (Windows Media Foundation) | works; `hevc_mf` and `av1_mf` fail | 0.15 s |

So settings for Intel and AMD can't be tried here.

**Speed, size and quality.** 20 s of 1080p with 25 frames per second. A is FFmpeg's moving test picture, B a zoom into a fractal, both with noise. VMAF is Netflix's measure from 0 to 100; it was taken from every fifth picture, with a clip that was itself compressed almost without loss as the original.

| Encoder | A: time, kbit/s, VMAF | B: time, kbit/s, VMAF |
| --- | --- | --- |
| libx264, crf 23, medium | 5.6 s, 18671, 96.9 | 4.4 s, 16255, 92.4 |
| h264_nvenc, cq 23, p4 | 1.4 s, 11860, 98.0 | 1.4 s, 14124, 91.2 |
| h264_nvenc, cq 23, p7 | 2.7 s, 14127, 98.5 | 2.3 s, 14353, 91.4 |
| h264_nvenc, cq 28, p5 | 2.2 s, 5593, 96.2 | 2.1 s, 8029, 83.0 |
| libx265, crf 28, medium | 6.7 s, 3436, 93.7 | 8.8 s, 8284, 90.1 |
| hevc_nvenc, cq 28, p5 | 1.5 s, 5797, 95.4 | 1.6 s, 7808, 83.6 |
| av1_nvenc, cq 35, p5 | 1.5 s, 4434, 96.9 | 1.5 s, 7599, 85.0 |

And with 8 s of the same clips, preset p5: libx265 crf 25 gave 5961 and 7966 kbit/s with VMAF 95.5 and 90.0; hevc_nvenc cq 25 gave 9321 and 9631 with 97.7 and 95.1; av1_nvenc cq 30 gave 7304 and 10115 with 98.2 and 94.6.

These clips are generated and noisy, so they don't stand for real films. Real films are known to need more bits on the card for the same quality; that isn't shown here. The times are single runs on a computer in use.

**HLS.** Four sizes of clip A in one run: 5.7 s with libx264 medium, 3.0 s with h264_nvenc p5. The smaller sizes were about twice as large on the card. By default the card ignored `-force_key_frames`: segments were 10 s long instead of 6. With `-forced-idr 1` they were 6, 6, 6 and 2 s in every size.

**Many at once.** 12 encodes in one FFmpeg worked, 16 failed, after some had started: "Error while opening encoder". The driver sets that limit; older ones allow 3, 5 or 8. Two jobs of 1080p took 2.2 s together and 2.1 s alone, so they don't slow each other down.

**What it refuses**, each with "Error while opening encoder - maybe incorrect parameters such as bit_rate, rate, width or height":

- H.264 wider than 4096 (H.265 with 7680 x 4320 works)
- pictures of 144 x 80 and smaller in H.264; 160 x 90 works
- H.264 with 10 bits or 4:2:2; H.264 with 4:4:4 works
- AV1 with 4:4:4

**Settings have other names.** `-crf` is ignored with a warning; the counterpart is `-rc vbr -cq <0 to 51> -b:v 0`. `-preset veryfast` fails; there are `p1` to `p7`. `yuv420p10le` is accepted for H.265 and becomes `p010le` with a warning.

**Found by the reviewer**, on the same PC:

- Without a quality and a bitrate, the card gives about 2 Mbit/s: 2.06 in H.264, 2.5 in H.265 and 2.4 in AV1, at 1080p.
- `-b:v 0` isn't unlimited: on a noisy clip, cq 18 and cq 23 gave the same size, until `-maxrate` was raised. So the sizes and VMAF values above that come near 19 Mbit/s in H.264 or 11.5 in H.265 may be held down by that limit.
- The useful reason, such as "10 bit encode not supported", is often only a warning; the error is "No capable devices found".
- `CUDA_VISIBLE_DEVICES=-1` hides the card from FFmpeg.
- 14 encodes at once failed. A picture of 142 x 426 failed, 146 x 426 worked.

## Decisions

By the reviewer on 2026-12-23, except for "The card is busy" and "Service from before this piece", which came out of the review of the code.

| Question | Decision | Why |
| --- | --- | --- |
| How is the card chosen? | Ask `FFmpeg` first and get a `VideoEncoder`. | With a setting that is only resolved at the start, `arguments()` and `equals` would be untrue until then, and starting would block. Constants such as `H264_NVIDIA` let people skip the check, and have no "if possible". |
| Which makers? | Only NVIDIA. No maker is in a public name, so others can follow. | Settings for Intel and AMD can't be tried here. Media Foundation may use the processor, so the answer could be untrue. |
| Who keeps the answer? | The caller. | `FFmpeg` has no state that changes, and a stored answer goes stale. |
| Quality and speed | The same numbers and presets, translated. No table of what cards refuse. | "If possible" is only simple if the code doesn't change with the encoder. Limits differ by card, so a table would refuse what newer ones can do. |
| The card fails | Fail with advice. | Starting again in the middle loses the work and hides a job that takes several times as long. The caller can choose the processor. |
| HLS with some sizes refused | Fail. | A mix would make it unclear what was used. |
| Jobs at once in the engine | Stays 2. | Two HLS jobs with the default sizes use 8 encodes. |
| The card is busy when a job is added | It is refused, although it might only have had to wait. | The check is there to say at once what can't work. The text says that it is busy, and to try again later. |
| Service from before this piece | Program and service compare a protocol number besides the version. | The messages changed, but the version didn't. Without it, every new job failed with a text that wasn't true. |
| Default in the CLI | The processor; the card is a demand. | A person is there and can choose again. A job that is silently slow is the worse surprise. |

## Left out

Decoding and scaling on the card; Intel, AMD, Media Foundation, VAAPI and Apple; choosing between several cards; a second try on the processor; counting free encodes; lossless and `-tune`; remembering the choice in the CLI; a list of what the card can do.

## Not tested

Encoding with FFmpeg 6.1 on a card, other cards and drivers, a card on Linux, and a card that fails in the middle of a run.
