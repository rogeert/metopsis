# Feature Specification: Right Colours for HDR Films

**Feature**: `013-hdr-colours`

**Created**: 2026-12-24

**Status**: Asked for by the owner. Built.

**Input**: Owner: "Fix hdr".

HDR films, such as those of many phones, are brighter and more colourful than ordinary screens can show. Everything that Metopsis makes from them has 8 bits for ordinary screens, and looked pale. Now the colours are converted. Nothing has to be called for that.

## Rules

- HLS packages, `trim`, `join`, `thumbnail` and `thumbnails` convert films in HDR10 and HLG. That includes Dolby Vision with an HLG or HDR10 picture in it, which FFmpeg reads as such. Nobody tried a real one yet.
- Up to half of the brightness of white, everything stays as it is. What is brighter is moved closer together, so that lights keep their shape. From 1000 candela per square meter on, everything is white.
- The picture gets its size before the conversion, because that is slow.
- What the film says about its brightness isn't copied, because it no longer fits.
- If only the file around the video names the colours, FFmpeg 6.1 doesn't tell, and the film looks pale. 9.1 does.
- Films that don't say which colours they use are taken as BT.2020, which nearly all are.
- Dolby Vision without a picture for other screens (profile 5) can't be converted, so its colours look wrong. FFmpeg can't always tell that a film is one; if it can, the log has a warning.
- An FFmpeg without the filter `zscale` fails, and the message says to install one with zimg.
- Commands that callers write themselves aren't changed. They know nothing about their input.

JPEG and WebP pictures had slightly wrong colours for HD films, because programs read them with the formula of old films. They are converted to that now, if the film names its formula, as most do.

## Measured

A film with 14 known colours was made from the formulas of ITU-R BT.2100 and BT.2408, and converted back. The table has the mean difference to what an ordinary screen should show, from 0 to 255, without the brighter ones. FFmpeg 6.1.1 and 9.1 agree.

| Way | HDR10 | HLG |
| --- | --- | --- |
| None, as before | 44.9 | 24.7 |
| `hable` with white at 100, as often found on the web | 23.2 | 25.9 |
| `mobius` with white at 100 | 14.4 | 20.2 |
| `mobius` with white at 203, from 0.3 on | 8.8 | 13.2 |
| **The same, from 0.5 on, and exact for HLG** | 4.5 | 4.4 |
| Cut off at white | 1.1 | 8.5 |

Most of the remaining difference is white itself, which becomes 229 instead of 255 to leave room for lights. Cutting off is closer for the rest, but lights lose their shape.

50 pictures in 4K, made smaller to 1080p on four cores: 0.8 s without conversion, 1.9 s for HDR10, 3.3 s for HLG, and 10 s if the size is changed afterwards. Twenty pictures of a 4K film in full size take 10 GB of memory with FFmpeg 6.1.1, and 5.6 GB if it isn't HDR; with a width of 320 there is no difference.

## Decisions

| Question | Decision | Why |
| --- | --- | --- |
| A setting, or always? | Always. | The result has 8 bits and is for ordinary screens, so there is no use for the other colours. |
| `scale` of FFmpeg 9.1, which converts too? | No. | 6.1 can't, and it cuts off or makes everything dark. |
| The brightness that the film names as its highest? | Ignored. | It is often missing or wrong, and films would differ from each other. |
| The graphics card? | No. | It needs other filters for each vendor. |

## Left out

Keeping HDR in the result, Dolby Vision profile 5, and the filters of graphics cards.
