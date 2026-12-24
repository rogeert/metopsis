# Feature Specification: Encoding on Apple and AMD

**Feature**: `017-apple-and-amd`

**Created**: 2026-12-24

**Status**: Built. Not tried on real hardware yet

**Input**: The owner on 2026-12-24: "no intel, I want apple and amd", and "I have a Mac with M1, you can implement and then we can test later".

## Usage

Nothing changes for callers. `graphicsCardOrProcessor(codec)` and `graphicsCard(codec)` now also find these:

| System | Tried in this order |
|---|---|
| Windows | NVIDIA (`*_nvenc`), AMD (`*_amf`) |
| Linux | NVIDIA, then each AMD card (`*_vaapi`) |
| macOS | Apple (`*_videotoolbox`) |

The first that encodes a picture is used. Intel's encoders are never tried: on Linux, VA-API is used only for cards whose maker is AMD (`0x1002` in `/sys/class/drm/renderD*/device/vendor`).

## Rules

- `crf` goes from 1 to 51 on every card, and means about the same. NVIDIA takes it as it is.
- Apple's quality goes from 1 to 100, and higher is better: `102 - 2 * crf`, at least 1. This is a first guess, to be compared on the M1.
- AMD gets the number as a constant quantizer. For AV1, which counts to 255, it is multiplied by 4.
- The usual quality is 23 for H.264, 28 for H.265 and 35 for AV1, as for NVIDIA.
- Apple and AMD can't have a quality and a highest bitrate together on all chips. HLS needs the highest one, so there they get an average bitrate of two thirds of it. A simple film is then larger than on NVIDIA. The same goes for `Output.maxVideoKbps(...)`, which is new.
- Preset: Apple prefers speed for `FAST` and faster, and quality for the rest. AMD on Windows has three steps. On Linux it changes nothing.
- Pixels: `YUV420P`, `NV12`, `YUV420P10` and `P010`. Others are refused before the run, and 10 bits with H.264 too.
- FFmpeg would ask Apple for a key frame every 12 pictures. Metopsis asks for one every 250. An own `-g` still wins.
- AMD on Windows needs FFmpeg 8.0, because older versions can't place key frames, and then HLS segments would have other lengths. Older versions only warn about the option, so the trial reads that warning.
- For HLS, AMD on Windows also gets `-g 0`, because AMD's documentation asks for it when key frames are forced.
- AMD on Linux takes only pictures in the memory of the card. Metopsis opens the card with `-vaapi_device`, and puts `format=...,hwupload` at the end of the filters. An own `-vf` is refused; `videoFilter(VideoFilter.of(...))` works.
- One command can't use two AMD cards on Linux.
- Macs with an Intel chip have no constant quality, so the trial fails there and the processor encodes.
- If a later card is used although an earlier one seems to be there, the log says why that one failed.
- If all fail, the exception is for a card that seems to be there. The others are suppressed exceptions in it.

## Checked

- The arguments, by unit tests.
- That FFmpeg 9.1 accepts the AMD options on Linux up to the missing driver. FFmpeg's sources of 6.1, 7.1, 8.0 and the newest were read for all three.

## Not checked

- Any encode on Apple or AMD hardware: speed, quality, key frames, 10 bits.
- `GraphicsCardIntegrationTest` does that by itself on a computer that has such a card.
