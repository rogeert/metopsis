# Feature Specification: Ready-Made Recipes

**Feature**: `007-recipes`

**Created**: 2026-12-23

**Status**: Decided by the reviewer on 2026-12-23, being built

**Input**: The owner chose "More ready-made recipes" as the next piece: "Audio only, thumbnails, trimming and joining videos, each in one simple Java call and in the CLI menu. You review it as usual."

## How it looks

```java
MediaInfo film = ffmpeg.probe(Path.of("holiday.mp4"));

ffmpeg.run(Recipes.audioOnly(film, Path.of("holiday.mp3")));
ffmpeg.run(Recipes.thumbnail(film, Path.of("holiday.jpg")));
ffmpeg.run(Recipes.thumbnails(film, 12, Path.of("holiday.jpg")));   // holiday-01.jpg to holiday-12.jpg
ffmpeg.run(Recipes.trim(film, Duration.ofMinutes(2), Duration.ofMinutes(5), Path.of("beach.mp4")));
ffmpeg.run(Recipes.join(List.of(film, ffmpeg.probe(Path.of("party.mp4"))), Path.of("all.mp4")));
```

```text
metopsis audio <input> <output> [--replace] [--wait]
metopsis thumbnail <film> <picture> [--at <time> | --count <number>] [--width <pixels>] [--replace] [--wait]
metopsis trim <input> <output> [--from <time>] [--to <time> | --length <time>] [--fast | --graphics-card] [--replace] [--wait]
metopsis join <film> <film>... --output <file> [--graphics-card] [--replace] [--wait]
```

The menu gets four entries: "Only the sound ...", "Pictures from it ...", "Cut out a part ..." for one film or sound file, and "Join into one film ..." for several films.

```text
   Cut out a part                                    Join into one film

   holiday.mp4   52:11, 1920x1080                    1  beach.mp4       3:10   1920x1080
                                                   ▌ 2  party.mp4      12:04   1280x720
   From        2:00                                  3  home.mov        1:30   no sound
   To          5:00     the film ends at 52:11
   How       ‹ Exact, takes longer        ›          Makes  C:\Videos\beach-joined.mp4
   File name   holiday-part.mp4                             16:44 long, 1920x1080 like the first one
   Start                                                    Others get black bars if needed.

                                                     Enter start  U up  D down  C name  G card on

   Pictures from it                                  Only the sound

   How many  ‹ One           ›                       M4A    phones, browsers and players
   At          5:13                                  MP3    plays everywhere, also in old devices
   Size      ‹ Like the film ›                       FLAC   nothing more is lost, larger file
   File name   holiday.jpg
   Start                                             Makes  C:\Videos\holiday.m4a
```

## What FFmpeg does

Tried with generated films, with FFmpeg 9.1 on Windows and with 6.1.1 and 9.1 on Linux. They do the same, except where a difference is named.

### Trimming

| Case | Result |
|---|---|
| Encoded, `-ss` before `-i` | Exact to one frame. For a start between two pictures, 6.1.1 makes one picture more than 9.1, whose first picture comes 0.04 s after the sound |
| Copied, from 3.1 s, key frames every 2 s, 2 s wanted | Starts at the key frame before. MP4 hides the extra part with an edit list (2.1 s), MKV shows it (3.26 s) |
| Longer than the rest of the film | Ends with the film, exit code 0 |
| Start at or after the end, encoded | **Exit code 0 and a file without streams**; exactly at the end, 6.1.1 makes 0.005 s of sound |
| Start after the end, copied | **Exit code 0 and no warning.** The file claims 2 s, but no picture in it can be read |
| Rotated phone film | Encoded: turned for real. Copied: the rotation is kept |

### Joining

| Case | Result |
|---|---|
| Copied with the `concat` demuxer, films of the same kind | Right |
| Copied, other size, rate, codec, rotation, or one film without sound | **Exit code 0 and a wrong film**: 46.8 s instead of 20 s, missing sound, or half of the frames |
| Copied, one file missing | **Exit code 0 and only the first film** |
| Copied, same codec, size and pixel format, but encoded with other settings | Exit code 0; decoding errors in MKV. `extradata_hash` of ffprobe (`-show_data_hash md5`) differs for these, and is equal for films of the same kind |
| The warning "Non-monotonic DTS" | Comes for the sound of films of the same kind too, so it is no sign of a wrong film |
| List of files as a `data:` address instead of a list file | Works, also with quotes, `#`, `%`, spaces and letters such as `ä` in names. The length of a command limits it on Windows |
| Encoded with the `concat` filter, everything brought to one size, rate and sound format | Right for other sizes, rates, codecs, rotation, 10 bits, the same film twice, and 30 films |
| Encoded, a film without sound | Right with silence of its length from `anullsrc` |
| Encoded, sound shorter or longer than the picture | Right; the longer one counts |

### Pictures

| Case | Result |
|---|---|
| One picture with `-ss`, `-frames:v 1`, `-update 1` | Right for JPEG, PNG and WebP; a rotated film is turned |
| At or after the end, or after the start of the last frame | No file. 9.1 fails, **6.1.1 ends with exit code 0** |
| Several pictures, one input for each time, in one command | Fast and exact. One time past the end makes the whole command fail |
| Film with a cover picture | `0:V:0` takes the film. A sound file with a cover has no `V` stream |
| HDR film | Works, colours look pale |
| Any JPEG with 6.1.1 | The log says "deprecated pixel format used"; harmless |

### Sound

| Case | Result |
|---|---|
| AAC copied to M4A, encoded to MP3, Opus and FLAC | Right |
| AAC copied to MP3, MP3 copied to M4A | Exit code -22 and an empty file is left |
| Film without sound | Exit code -22, "matches no streams" |
| AAC copied to `.aac` | Right, but its length is only a guess: 10.1 s (6.1.1) or 12.1 s (9.1) for 10 s |
| Two audio tracks to M4A / to MP3 | Both are kept / exit code -22 |

### Progress

The time that FFmpeg reports at the end is the length of the result: 2 s for a part of 2 s, the sum for joined films (up to 0.05 s more with 6.1.1). For a picture it is the length of one frame.

### Found by the reviewer, with 9.1 on Windows

| Case | Result |
|---|---|
| `-abort_on empty_output` | A result without anything in it becomes a failure (exit code -22). Good runs stay the same. It doesn't notice a copied part after the end |
| Two parts of a fast MP4 trim, joined by copy | Equal `extradata_hash`, yet wrong: 5.34 s instead of 4.32 s, because the hidden pictures come back |
| Subtitles in a part | Start at a wrong time |
| Chapters in a part | Reach past its end |
| MPEG-TS and `.mpg`, `-ss` before `-i` | The first picture comes up to a second late. Seeking 10 s earlier and skipping the rest after `-i` is exact |
| Mono sound to AAC with about 4 bits for each sample: 192 kbit/s at 48 kHz, 128 at 32 kHz, 64 at 16 kHz | **FFmpeg 9.1 never finishes** if the track has short sounds between silence, such as a voice. In stereo, and with 6.1.1, it does. Seen with generated sounds only |
| 5.1(side) sound to Opus | Fails; as stereo it works |
| Film with 5 s of picture and 10 s of sound, part from 7 s | **Exit code 0 and only sound**, also with `-abort_on empty_output`. With `empty_output_stream` it fails, but so does a good part from a film whose sound has ended |
| A picture that stays for seconds, as in a slideshow or a recording of a screen, and a part that begins meanwhile | No picture until the next one, or none at all. With `-noaccurate_seek` and `fps=...:start_time=0` it is there from the start, and the sound stays exact |
| A film with an odd width or height to H.264 with `yuv420p` | Fails; one pixel less works |
| Copied FLAC from a part of an MKV | Says the length of the whole film |
| H.265 copied to `.m4v` | Fails, because FFmpeg takes its format for iPods. With `-f mp4` it works |
| WAV of more than 4 GB | FFmpeg warns that the file will be broken. `-rf64 auto` takes the larger kind of WAV when needed |
| Digits of other languages, such as Arabic, in a filter | Fails. Java writes them if the language of the computer has its own |
| Input and output are one file, spelled differently, with `-y` | The film is destroyed |
| 20 pictures from a 4K film in one command | 26 GB of memory with `-threads 1` only for the inputs, 2.2 GB with it for the inputs and the outputs |

## Rulings

### The library

| Question | Ruling | Reason |
|---|---|---|
| Shape | Static methods of one class, `Recipes`, that return an `FFmpegCommand`. | `overwrite()`, `existingOutputs()` and the engine work unchanged. A task that probes when it starts could take 30 s, and the engine would wait for it. |
| Film and facts | `MediaInfo` gets the component `Input input`. `HlsPackage.of(MediaInfo, Path)` is added; the old methods stay. | They can't be mixed up, and films to join are a simple list. |
| Format | The ending of the target decides. An unknown one is refused, with the list of those that work. | As with `Output.of(Path)`. An enum could contradict the name. |
| Every recipe | Adds `-abort_on empty_output_stream` (`trimFast`: `empty_output`), and refuses a target that is one of its inputs. | FFmpeg reports success for empty files, and destroys the film otherwise. |
| Length for percent | The Javadoc names it: of the film, `to` minus `from`, or the sum. None for pictures. | No new method is needed. |

### Audio only

| Ending | Copied if the sound is | Otherwise |
|---|---|---|
| `.m4a` | AAC | AAC, 192 kbit/s, mono 96 |
| `.mp3` | MP3 | MP3, 192 kbit/s |
| `.opus` | Opus | Opus, 128 kbit/s |
| `.flac` | never: it could say a wrong length, and nothing is lost | FLAC |
| `.wav` | PCM with 16 bits | the same |

More than two channels become stereo in M4A, MP3 and Opus. One track is taken: the first that is marked as default, otherwise the first. Tags stay, a cover is left out. A film without sound is refused.

### Thumbnails

- JPEG, PNG and WebP. One picture is taken at a tenth of the film, or at the start if the length is unknown or under a second.
- Several pictures, 1 to 20, come from the middle of equal parts, so never from the very start or end. `holiday.jpg` becomes `holiday-1.jpg` and so on, with as many digits as the number has.
- One input for each time, `-threads 1` for every input and output.
- The size is that of the film as shown; a width only makes it smaller, and is at least 16.
- Refused: a time at or after the end, several pictures if the length is unknown or a part is shorter than two frames, and files without a film, also if they have a cover.
- The end is that of the picture, not of the file: in MP4 and MPEG-TS from the length of the video stream, in MKV from its tag `DURATION`, otherwise the length of the file.
- MPEG-TS and `.mpg` seek in two steps. A picture that stays for long is found too. HDR is converted, as in [spec 013](../013-hdr-colours/spec.md).

### Trimming

- `trim` is exact and encodes; `trimFast` copies and starts at the key frame before. The plain name gives the right result.
- `trim`: H.264, crf 18, `yuv420p`, all audio tracks as AAC with 192 kbit/s, mono with 96, and more than two channels with 384. Mono below 44.1 kHz becomes 48 kHz, also in "audio only" and in a folder for streaming; the usual conversion of the CLI always gives AAC 48 kHz. `.mp4`, `.m4v`, `.mov` and `.mkv`; `trimFast` also `.webm`.
- An end after the end of the film is fine. Refused: a negative start, an end that isn't after the start, and a start at or after the end of the film.
- A start at or after the end of the picture is refused. For `trimFast` already one picture earlier, because a copied MP4 then shows nothing and FFmpeg calls it a success.
- `trim` fills the sound of a film with silence, to at least 0.1 s: `aresample=async=1:first_pts=0,apad=whole_dur=0.1,asetpts=N/SR/TB`. So sound that has ended, or begins later, never counts as empty, and only a missing picture lets the run fail. The lengths of the tracks aren't enough: MKV says 0 for sound that begins at 6 s.
- `trim` is exact to one picture. For a start between two pictures, FFmpeg 9.1 shows the first one up to a picture later than the sound; 6.1.1 doesn't.
- Accepted: an MKV without the tag whose sound is longer than its picture. `trimFast` then gives sound without a picture for a start in that rest.
- `trim` gives the film a steady frame rate: the one that it claims (`r_frame_rate`), 60 if that is above 240, half of it for interlaced films, and 30 for less than 10 pictures per second. A film that gets clearly faster than it claims gets 60. So a picture that stays for long is in the part from its start. Not covered: one that stays at the very end of a file which doesn't say how long; and in MPEG-TS and `.mpg` one that is older than 10 seconds.
- The filter for the steady rate moves each picture to the nearest place. If the start is about half a picture away from one (a third to two thirds), all pictures are moved a third of a picture earlier. Otherwise the rounding of MKV to milliseconds tips some of them to the other side, and the part stutters without any error: found by the reviewer in 2 to 6 % of all starts. Checked with 20 films (23.976 to 59.94, MKV, MP4, MPEG-TS, AVI) and 16 starts each: every picture is there once. So "exact" means at most two thirds of a picture, and up to two pictures in MPEG-TS and AVI.
- Known limits, found on Linux: with FFmpeg 6.1.1, a part of an MPEG-TS or `.mpg` film can show its first picture twice if the start is exactly half a picture away from the next one (9 of 360 parts; the rest of the part is right, and 9.1 doesn't do it). In an `.mpg` with only a few bytes for each picture, which real films don't have, both versions can also lose and double pictures later. In MKV, MP4 and MOV, 324 parts had every picture once in both versions.
- An odd width or height loses one pixel, by cutting it off: scaling makes text softer.
- `trimFast` names H.265 `hvc1` in MP4, M4V and MOV, for players of Apple.
- `trimFast` is refused for MPEG-TS and `.mpg`, and if the length is unknown and the start isn't 0, because nothing would notice a start after the end.
- `trimFast` leaves out audio tracks that end before the part. From MP4 to MKV, FFmpeg copies their last piece, and the part then starts up to the whole length earlier, with nothing to see.
- `trimFast` refuses FLAC: a copied part still says the old length. `trim` loses nothing for FLAC either.
- Subtitles, chapters, covers and data are left out; the log names the number of subtitle tracks. Sound files can be trimmed too, with the endings of "audio only".

### Joining

- It always encodes: a copied join can be wrong while every value looks alike, and it drops a missing film silently.
- The result is like the first film: its size as shown, its frame rate (at most 60; 30 if unknown). Others get black bars if needed. H.264, crf 18, `yuv420p`; AAC, 48 kHz, stereo, 192 kbit/s.
- One audio track for each film, chosen as for "audio only". A film without sound gets silence; without a known length it is refused. If no film has sound, the result has none.
- If the sound of a film is longer than its picture, the last picture stays until the sound ends.
- 2 to 50 films, each as often as wanted. Sound files are refused.

### The CLI

- `join` has `--output`: if the last name were the output, `join a.mp4 b.mp4 --replace` would destroy `b.mp4`.
- Times are `90`, `90.5`, `1:30` or `1:02:03.5`, read by one parser for commands and menu.
- Protocol 4; asking for the state and stopping the service stay byte for byte the same.
- The saved list gets version 2 with records of its own. Version 1 is read and turned into it. An older Metopsis refuses to start with a list of version 2 and leaves it alone.
- "In use" and "is also the output" look at every input and every output. A recipe that had to wait is made anew at its turn, so a film that changed meanwhile is noticed.
- "Run again" opens the screen of the recipe with all old values and inputs.

Decided while building:

- The service tells which ending a very fast cut would have (`fastCutEnding`), instead of only whether it works. The menu needs both, and only the service knows the format.
- Messages of the library don't name its methods ("Cut it exactly instead."), because the CLI shows them too.
- `smallThumbnail` takes a width without a time. As `thumbnail(film, 90, target)` it looked like a time in seconds.
- `-threads 1` for all inputs and outputs of pictures, `trimFast` without FLAC, and the rule for AAC were confirmed by the reviewer after the fact.
- FFmpeg 9.1 ends many failures with "Nothing was written into output file". So the advice about the time comes last, after that for encoders.
- The text for a wrong time is "This isn't a time: 1,5. Write 1:30, or 90 for seconds.": the longer one didn't fit a window with 80 columns.
- "Cut out a part" has "Encode on" as a field, not `G`, which is a letter in its text fields.
- An input that another job is still writing is refused before it is read: an unfinished film gives a confusing reason.
- The first typed character replaces a suggested time; Backspace changes it instead. Otherwise the natural first action, typing a time, ended in "0:001:30".
- `--count 1` makes the usual single picture, as "One" in the menu does. The menu can't tell them apart when a job runs again.
- The limits of the recipes, such as 20 pictures and 50 films, are only in the library. So a wrong number is refused by the service with exit code 1, while numbers that never make sense, such as 0, are wrong usage with exit code 2.
- A reason that is too long for one line of the menu gets two. In a low window, empty lines go first.
- "Only the sound ..." replaced the goal "Only the sound": it did the same, but always encoded.

## Left out on purpose

Joining without encoding, joining sound files, subtitles and chapters in parts and joined films, choosing an audio track, covers, turning HDR into SDR, more than 20 pictures, fades, and other codecs than H.264.
