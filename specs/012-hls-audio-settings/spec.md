# Feature Specification: Audio Settings of HLS Packages

**Feature**: `012-hls-audio-settings`

**Created**: 2026-12-24

**Status**: Asked for by the owner. Built.

**Input**: Owner: "add bitrate and channel settings".

This adds to [spec 004](../004-hls/spec.md).

## How it looks

```java
HlsPackage hls = HlsPackage.of(film, Path.of("holiday-stream"))
        .audioKbps(448)
        .maxAudioChannels(HlsAudioChannels.SURROUND_5_1);
```

## Rules

- `audioKbps` is the bit rate of each audio track, from 32 to 640. Without it, a track gets 128, or 384 in 5.1.
- The rate is for all tracks, so it also replaces the 384 of 5.1.
- A mono track gets at most 128, whatever was asked for. FFmpeg lowers what AAC doesn't allow, such as more than 576 for stereo at 48 kHz.
- `maxAudioChannels` is the most a track can have: `MONO`, `STEREO` or `SURROUND_5_1`. Without it, that is stereo.
- A track is never spread to more channels than it needs: mono stays mono, and stereo stays stereo. Tracks with 3 to 5 channels become 5.1 if it is allowed, and the missing channels are silent. An unknown number counts as stereo.
- `CHANNELS` in the master playlist says what each track got. `BANDWIDTH` is measured from the segments, as before.

## Measured

FFmpeg 9.1 can encode mono AAC for ever if short sounds are between silence ([spec 007](../007-recipes/spec.md)). On 2026-12-24, that sound was encoded at 315 combinations of rate, channels and bit rate:

| Channels | 16, 22.05, 32, 44.1 and 48 kHz |
| --- | --- |
| Mono, 64 to 320 kbit/s | Hangs at 64 with 16 kHz, 128 with 32 kHz, 176 with 44.1 kHz and 192 with 48 kHz. Finishes at the others |
| Stereo, 64 to 512 kbit/s | Finishes, also with sound on one side only |
| 5.1, 128 to 768 kbit/s | Finishes, also with sound in the center only |

FFmpeg 6.1.1 finishes all of them.

## Decisions

| Question | Decision | Why |
| --- | --- | --- |
| A number or an enum for the channels? | An enum. | AAC in HLS is played as mono, stereo or 5.1. A 3 or a 7 would compile and play nowhere. |
| The most channels, or exactly this many? | The most. | A package has all tracks of the film, and a mono comment doesn't get better in 5.1. |
| A rate for each layout? | One for all. | Two calls make two packages; more settings can come later without a break. |
| What if mono gets a higher rate? | It is lowered without an error. | The rate is for all tracks, and one of them being mono is no mistake of the caller. |

## Left out

Other codecs for the sound (AC-3 and E-AC-3, which many browsers can't play), a second stereo track beside a 5.1 track, and loudness.
