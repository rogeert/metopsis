# Feature Specification: CLI service

**Feature**: `003-cli-service`

**Created**: 2026-12-23

**Status**: The owner accepted the menu on 2026-12-23 ("yes I like it but I want it on the terminal"). Built, and accepted by the owner on 2026-12-23.

**Input**: Owner: "The cli I want it to have a menu where I can start, stop, check state jobs. it must be like a service." Decided on 2026-12-23: "Accept, show the menu first". This piece is `metopsis-cli`.

**Place in the project** (2026-12-24): the owner calls the CLI "just a testing bench". It tries the library by hand and doesn't decide what the library offers.

## The menu

`metopsis` opens the menu. **[menu-preview.html](menu-preview.html) shows it in colour, moving, and reacting to keys and clicks**: open it in a browser. Its jobs are made up. The pictures below show the same screens without colour, for a terminal of 80 columns.

The owner asked on 2026-12-23 for colours, more life and easier use. So:

- **Three times Enter start a job**: New job, the file, the goal. Everything else has a sensible default and can be changed.
- **Goals instead of codecs**: "Play everywhere", "Make it smaller". Codecs and FFmpeg options are one step further.
- **The keys that work right now are always in the last line.** Up, Down, Enter and Esc are enough to start a job and to look at jobs.
- **Colours have a meaning**: blue to green for running, yellow for waiting or a question, green for done, red for failed, violet for stopped. A symbol and a word always say the same, so nobody needs to see the colours.
- **It moves while something runs**: a sign beside the name, bars that grow smoothly with a light running along them, and a message when a job has started or ended. When nothing runs, nothing moves.

### Main menu

```text
 ⠴ Metopsis                  ● 2 running   ○ 1 waiting   ✓ 2 done   × 1 failed
 ──────────────────────────────────────────────────────────────────────────────

   + New job

   NOW
▌  7  holiday.mkv           ████████████████▏━━━━━━━━━  62 %  5 min left
   8  drone-4k.mp4          ██▉━━━━━━━━━━━━━━━━━━━━━━━  11 %  37 min left

   NEXT
   9  interview.mov         ○ waiting    next

   FINISHED
   6  podcast.wav           ✓ done       14:40, took 9 s
   5  concert.mkv           ■ stopped    14:31, after 2 min
   4  old-tape.avi          × failed     No space left on device
   3  wedding.mov           ✓ done       14:02, took 6 min

   More ...

 You can quit at any time: the jobs go on.
 ──────────────────────────────────────────────────────────────────────────────
  ↑↓  move    Enter  details    S  stop    N  new job    Q  quit
```

The newest finished jobs come first, as many as fit, and at most five waiting ones. If there are more, the line "All jobs" opens the whole list, which scrolls. The selection stays on its job when the list moves. The first time, there is only "New job" and one sentence about what to do.

### New job, step 1: the file

```text
   Which file?   Pick one, type to search, or drag a file into this window.

   C:\Videos\▏

     ..\                                   folder    one folder up
   ✓ holiday.mkv                           6.8 GB    today
   ✓ interview.mov                         2.1 GB    today
▌    concert.mkv                          11.4 GB    yesterday
     birthday.mp4                          940 MB    yesterday

 2 files selected. Each becomes a job.
 ──────────────────────────────────────────────────────────────────────────────
  ↑↓  move    Enter  next    Tab  select several    Esc  back
```

It shows folders and files with the ending of a media file, newest files first. Enter opens a folder, and `..` goes up; above a drive, the drives are listed. It starts in the folder that was used last; the first time in the current folder, or in the user's folder for videos if the current one has no media files.

Typing searches in the names. A whole path or an address such as `https://example.com/live.m3u8` works too, and everything that is pasted or dragged in counts as one piece, with its quotes removed. Tab selects, because names can contain spaces. A file that a job is still writing is marked as such and can't be chosen. A file that FFmpeg can't read is reported here.

### New job, step 2: the goal

```text
   What do you want?

   holiday.mkv   1 h 24 min, 1920x1080, 2 audio tracks, 6.8 GB

▌  Play everywhere           TVs, browsers and phones
   Make it smaller           usually smaller, slow; needs a newer player
   For a phone               at most 720 lines, small file
   Only the sound            drops the picture
   For streaming (HLS)       a folder for a website, in several sizes
   Change the format only    very fast, no loss of quality
   Choose myself ...         picture, quality, sound and name

   Makes  C:\Videos\holiday-2.mp4
          holiday.mp4 exists already and stays as it is.
 ──────────────────────────────────────────────────────────────────────────────
  ↑↓  move    Enter  start    C  name    G  card on    X  FFmpeg    Esc  back
```

Enter starts the job. The new file goes next to the original, or into the current folder if the input is an address or its folder can't be written. If the name is taken, by a file or by a job that hasn't finished, the service adds `-2`, `-3` and so on, in the same step in which it adds the job.

`C` changes only the name; the goal stays. If a file with that name exists, the menu asks, and only Y replaces it:

```text
 holiday.mp4 exists already. Replace it?
 ──────────────────────────────────────────────────────────────────────────────
  Y  replace it    N  another name
```

Four more entries lead to the recipes of [spec 007](../007-recipes/spec.md): "Only the sound ...", "Pictures from it ...", "Cut out a part ..." and "Join into one film ...". The first took the place of the goal "Only the sound" below.

Only goals that fit the input are offered. A sound file has "Play everywhere" (`.m4a`, AAC) and "Keep every detail" (`.mka`, FLAC). A film without sound has no "Only the sound". A cover picture doesn't count as a film.

| Goal | File | Picture | Sound |
| --- | --- | --- | --- |
| Play everywhere | `.mp4` | H.264, CRF 23, 8 bits, 4:2:0 | AAC |
| Make it smaller | `.mp4` | H.265, CRF 25, marked `hvc1` for Apple players | AAC |
| For a phone | `-phone.mp4` | as Play everywhere, the shorter side at most 720, never enlarged | AAC |
| Only the sound | `.m4a` | none | AAC |
| For streaming (HLS) | folder `-stream` | H.264 in several sizes | AAC |
| Change the format only | `.mkv` | copied | copied |

"For streaming" makes an HLS package, as [specified](../004-hls/spec.md). The menu says that players open `master.m3u8` in it, and how many subtitle tracks are left out, if the film has any that streaming can't have, such as those made of pictures. Text subtitles are kept. A folder that exists is only replaced if nothing but an earlier package is in it. Otherwise the job fails, says why, and changes nothing.

All audio tracks are kept. Subtitles are not, except for streaming and with FFmpeg options. Odd picture sizes are made even, because H.264 needs that. For an HDR film, "Play everywhere", "For a phone" and "For streaming" say that its colours can look pale. When a job is done, its details show both sizes, because "smaller" can't be promised.

"Choose myself" changes a value with Left and Right. Enter goes to the next line, and only starts the job on "Start":

```text
▌  Picture     ◂ H.264, plays everywhere     ▸
   Quality     ◂ Normal                      ▸
   Encode on   ◂ Processor, smaller file     ▸
   Sound       ◂ AAC, plays everywhere       ▸
   File name     C:\Videos\holiday-2.mp4
   Start
```

Picture: H.264, H.265, copy or none. Quality: high, normal or small, which is CRF 18, 23 or 28 for H.264 and 20, 25 or 30 for H.265. Sound: AAC, Opus, copy or none. Only what fits the ending of the file is offered: `.mp4`, `.mkv`, `.mov`, and `.m4a` for sound. Other formats work with FFmpeg options.

"FFmpeg options" is one line. Spaces separate the options, double quotes keep spaces together, and a backslash is an ordinary character:

```text
   ffmpeg -i ... -c:v libx264 -crf 20 -vf scale=1280:-2 -c:a copy▏

   Makes  C:\Videos\holiday-2.mp4
   Spaces separate the options. Use full paths for other files.
```

### Details

```text
   holiday.mkv

   █████████████████████████████████████▎━━━━━━━━━━━━━━━━━━━━━━   62 %

   Time left  about 5 min     52:11 of 1:24:10
   Speed      7.3 times playing speed   ▄▅▆▆▇▆▇█▇▇▆▇
   Written    812 MB

   From       C:\Videos\holiday.mkv
   To         C:\Videos\holiday.mp4
   Settings   H.264, normal quality; AAC
 ──────────────────────────────────────────────────────────────────────────────
  S  stop    Esc  back
```

The small curve is the speed since the details were opened, calculated from the progress between two answers, because FFmpeg only gives an average. A job that failed shows what FFmpeg said:

```text
   × It failed at 14:22. FFmpeg says:
     Error writing trailer of C:\Videos\old-tape.mp4:
     No space left on device
 ──────────────────────────────────────────────────────────────────────────────
  R  run again    Esc  back
```

`R` works for jobs that failed, were stopped or cancelled. It opens the goals with the same file and the old goal or options selected. The old, incomplete file stays, and the new one gets another name.

The other endings:

```text
   ✓ done         14:02, took 6 min
   ✓ done         14:02, took 6 min. FFmpeg reported errors:
   ■ stopped      14:31, after 2 min. The file ends early, but plays.
   ■ aborted      14:31. FFmpeg did not finish the file; it may not play.
   ■ cancelled    before it started. Nothing was written.
```

The length of some inputs is unknown, such as a live stream, and FFmpeg options can change it, such as `-t 60`. Then there is no percentage and no time left; the bar becomes a light that runs from side to side, beside the time done so far.

### Stopping

The question takes the place of the message line, so that the list stays visible:

```text
 Stop holiday.mkv at 62 %? What is done so far stays.
 ──────────────────────────────────────────────────────────────────────────────
  Y  yes    N  no, keep it
```

Without a known length there is no percentage in it. For a job that waits: `Take interview.mov off the list? It hasn't started, so nothing is lost.` If the job ends while the question is open, the question goes away. Until FFmpeg has finished the file, the job shows `finishing ...`.

### More

```text
▌  Stop all jobs         running ones end early, waiting ones are cancelled
   Clear finished jobs   takes them off the list; their files stay
   Stop the service      running jobs end early, waiting ones are cancelled
   Help                  all keys and commands
   Quit                  the jobs go on

   Service    ● running since today, 09:14, process 18244
   Version    Metopsis 0.1.0, FFmpeg 9.1
   At once    2 jobs
   Log        C:\Users\anna\.metopsis\service-0.log
```

Both stops ask first. While the service finishes its last files, the menu says so. After that it offers to start the service, but doesn't do so by itself.

### When something is wrong

These screens have the same look, with their keys in the last line. Where a choice stops jobs, Enter asks first and only Y does it. While the service starts, `Starting the service ...` shows for a moment.

It doesn't start:

```text
 The service can't start: C:\Users\anna\.metopsis can't be written.
 Give yourself access to that folder, or name another one in the environment
 variable METOPSIS_HOME.

 > Try again
   Quit
```

If its socket can't be made there, for example because the path has more than about 90 characters, it says that instead and asks for a short folder on this computer.

It doesn't answer:

```text
 The service doesn't answer. It is process 18244, started today at 09:14.
 Wait a moment. If that doesn't help, end this process in the Task Manager;
 its running jobs are interrupted then, and FFmpeg may go on.

 > Try again
   Quit
```

It ended without being asked to. This shows in an open menu:

```text
 The service has ended unexpectedly. Jobs that were running are interrupted.
 The others are kept, and go on when the service is started again.
 The log: C:\Users\anna\.metopsis\service-0.log

 > Start the service again
   Quit
```

FFmpeg is missing:

```text
 FFmpeg was not found on the PATH.
 Install FFmpeg 6.1 or later and open a new terminal, or name its folder:
     metopsis service start --ffmpeg C:\ffmpeg\bin
 To name it for good, set the environment variable METOPSIS_FFMPEG_HOME.

 > Quit
```

The service is another version, for example after an update:

```text
 The service is still version 0.1.0, but this menu is 0.2.0.
 2 jobs are running. To use the new version, the service must be restarted.

 > Quit and let the jobs finish
   Stop the jobs and restart the service
```

### Other terminals

- The menu uses the 16 colours of the terminal's own theme, so it also fits a light one. Only the bars have more, where the terminal can show them. Text that matters less is mixed from the terminal's own text and background colours, with a contrast of at least 4.5 to 1. If the terminal doesn't tell them, or its own text has less contrast than that, it looks like ordinary text.
- The filled part of a bar is as thin as the rest, so that the bars of two lines stay apart. Without colours, or with fewer than 256, it is a thick block, as in the pictures above, because only the shape can tell then.
- `NO_COLOR` or `--no-color` turns the colours off, and `--calm` the movement.
- `--ascii` uses only plain signs: `#` and `-` for bars, `*`, `+` and `x` for the states, `>` for the selection. It is the default in the old Windows console, and on other systems where the encoding isn't UTF-8, because a program can't find out which symbols a font has. Without a language, as in cron, the start script for Linux chooses UTF-8, because Java couldn't open every file otherwise; `--ascii` helps if signs are missing then.
- If it can't move the cursor, `metopsis` says so, lists the commands and ends with exit code 2. There is no second menu with numbers instead of arrow keys.

If input or output isn't a terminal at all, `metopsis` alone prints the help and ends with exit code 2, so that a script never waits for a key.

## Commands for scripts

```text
> metopsis start holiday.mkv holiday.mp4
Job 7 started: holiday.mkv

> metopsis start holiday.mkv small.mkv --video h265 --quality small --audio opus
Job 8 is waiting: holiday.mkv

> metopsis start holiday.mkv tablet.mp4 --replace -- -vf scale=1280:-2 -c:a copy
Job 9 is waiting: holiday.mkv

> metopsis start holiday.mkv holiday-stream --hls
Job 10 is waiting: holiday.mkv

> metopsis start concert.mkv concert.mp4 --wait
Job 11 is waiting: concert.mkv
Job 11 completed: C:\Videos\concert.mp4

> metopsis list
 6  completed     -  podcast.wav
 7  running    62 %  holiday.mkv
 8  waiting       -  holiday.mkv

> metopsis status 7
Job 7: holiday.mkv
State:    running since 14:52
Progress: 62 %, about 4 min left
Input:    C:\Videos\holiday.mkv
Output:   C:\Videos\holiday.mp4

> metopsis stop 7
Job 7 is stopping.

> metopsis stop --all
2 jobs are stopping, 1 was cancelled.

> metopsis status
The service is running (version 0.1.0, process 18244).
2 jobs are running, 1 is waiting, 4 have finished.

> metopsis service start
The service is running (version 0.1.0, process 18244).

> metopsis service stop
The service can't stop: 3 jobs haven't finished.
Wait for them, or stop them too: metopsis service stop --stop-jobs

> metopsis service stop --stop-jobs
3 jobs were stopped. The service has ended.
```

| Command | What it does |
| --- | --- |
| `metopsis` | Opens the menu. `--no-color`: without colours. `--calm`: without movement. `--ascii`: with plain signs. |
| `metopsis start <input> <output>` | Adds a job. `--video h264\|h265\|copy\|none`, `--quality high\|normal\|small`, `--audio aac\|opus\|flac\|copy\|none`, `--replace`, `--wait`. FFmpeg options after `--` take the place of the first three, and can't be mixed with them. Without any: H.264, normal, AAC. `--hls` makes a folder for streaming, and can't be mixed with other settings either. `--graphics-card` encodes there; see [spec 005](../005-graphics-card/spec.md). |
| `metopsis audio`, `thumbnail`, `trim`, `join` | Jobs from ready-made recipes; see [spec 007](../007-recipes/spec.md). |
| `metopsis list` | All jobs, in the order in which they were added. |
| `metopsis status [number]` | The service, or one job. |
| `metopsis stop <number>` or `--all` | Stops jobs, without asking. |
| `metopsis clear` | Takes all finished jobs off the list. Their files stay. |
| `metopsis service start` | `--ffmpeg <folder>`, `--jobs <number>` at once. Fine if it already runs. With `--ffmpeg`, or another `--jobs` than it uses, it says that they have no effect and ends with exit code 1. |
| `metopsis service stop` | `--stop-jobs` to do it even if jobs aren't finished. |

`metopsis --help`, `metopsis <command> --help` and `metopsis --version` work as usual.

| Exit code | Meaning |
| --- | --- |
| 0 | Done. With `--wait`: the job completed. |
| 1 | It didn't work: the message says why. With `--wait`: the job failed or was stopped. Also for a job number that isn't in the list. |
| 2 | The command was typed wrongly. |
| 3 | The service isn't running, so there is nothing to list, stop or show. |
| 4 | FFmpeg is missing or too old. |
| 5 | The service is another version. |
| 130 | Ctrl+C ended the waiting of `--wait`. The job goes on. |

Results go to the normal output, and problems to the error output.

On Windows, the start script is a `.cmd` file. After Ctrl+C in `--wait`, Windows itself then asks "Terminate batch job (Y/N)?", as for every such file, and the exit code is the one Windows gives.

## User Scenarios & Testing

### User Story 1 - Start, watch and stop jobs in a menu (Priority: P1)

**Why this priority**: It is what the owner asked for.

**Independent Test**: Drive the menu with keys through a simulated terminal and compare the screens.

**Acceptance Scenarios**:

1. **Given** no service, **When** the menu opens, **Then** the service starts and the menu shows no jobs.
2. **Given** a running job, **When** the menu is closed and opened again, **Then** the job has gone on and is listed.
3. **Given** a running job, **When** it is stopped and confirmed, **Then** it shows `finishing ...` and then `stopped`.
4. **Given** an output that exists, **When** a job is started from a goal, **Then** the new file gets another name.
5. **Given** a file in the current folder, **When** Enter is pressed on New job, the file and the goal, **Then** the job is added.
6. **Given** several selected files, **When** a goal is chosen, **Then** each becomes a job with a file name of its own.

### User Story 2 - Use it from a script (Priority: P2)

**Why this priority**: It makes the service useful without a person.

**Independent Test**: Run each command as a program and compare output and exit code.

**Acceptance Scenarios**:

1. **Given** no service, **When** `start` is called, **Then** the service starts, the job is added and the command returns without waiting for the job.
2. **Given** `--wait`, **When** the job fails, **Then** the reason is printed and the exit code is 1.
3. **Given** a script that captures the output of `start`, **When** the service was started by it, **Then** the script goes on, because the service doesn't hold its output open.

### User Story 3 - A service that takes care of itself (Priority: P3)

**Why this priority**: The other two rely on it.

**Independent Test**: Start it several times at once, crash it, and connect with another version.

**Acceptance Scenarios**:

1. **Given** no service, **When** several start at once, **Then** exactly one stays and all callers use it.
2. **Given** a service that crashed, **When** the next one starts, **Then** it isn't confused by files that were left.
3. **Given** jobs that aren't finished, **When** the service is asked to stop, **Then** it only does so if stopping the jobs was asked for too.

## Edge Cases

- The terminal is narrower than 80 columns or changes its size. Long names are cut in the middle, so that their ending stays visible.
- A name with characters that the terminal can't show, or with control characters, which must never reach the terminal.
- A dragged file name comes with quotes or escapes.
- A job disappears from the list, because 100 newer ones have finished, while its details are open.
- Ctrl+C in the menu closes the menu. In `--wait` it ends only the waiting, and says so.
- The output is the input, or is already the output of a job that hasn't finished.
- The computer sleeps, or the user logs out.

## Requirements

### Functional Requirements

- **FR-001**: There MUST be at most one service for each user on a computer, whatever starts at the same time.
- **FR-002**: The menu, `start` and `service start` MUST start the service if needed. No other command does. The menu MUST NOT start it again after the user stopped it.
- **FR-003**: The service and its jobs MUST go on when the menu, the terminal or the script that started it ends, also after Ctrl+C there.
- **FR-004**: Only the user who runs the service MUST be able to connect to it. It MUST refuse to run with administrator rights or as root, and to use a folder that others can enter.
- **FR-005**: A request MUST be answered within 5 seconds or reported as failed; checking an input may take 30, also when a job for streaming, from a recipe or with FFmpeg options is added: the first two check the input again, the third looks through a series that can have very many files. A job with several inputs may take 5 seconds more for each further one. If adding a job isn't answered, the message MUST say that the job may exist and to look at the list first. One client MUST NOT hold up another.
- **FR-006**: A damaged, too long or unknown request MUST end only its own connection.
- **FR-007**: Input and output MUST be made absolute by the client, because the service runs in the Metopsis folder. Text with `://` is an address and stays as it is, but only network protocols are allowed. Others, such as `file:` or `subfile:`, would escape the checks of FR-008.
- **FR-008**: The output MUST NOT be the input, nor the input or output of a job that hasn't finished, and an unfinished output MUST NOT be an input, also under another spelling or through a link. For a folder, everything inside it counts too. The service checks this in the same step in which it adds the job.
- **FR-008a**: If FFmpeg options make several files, all that exist count as the output, as [spec 001](../001-run-ffmpeg/spec.md#outputs-that-exist) says. `start` refuses and names the first one; the menu gives a new series a number, as in `s-%03d-2.png`, or asks `s-001.png exists already. Replace all that are in the way?` With `--replace`, none of them may be an input or in use. If another output among the options exists, no number helps, so the job is refused.
- **FR-009**: The percentage MUST come from the length of the result: that of the input, of the part, or of all joined films. Without one, or if expert options can change the length, there is none.
- **FR-010**: The last line of the menu MUST show the keys that work at that moment. No meaning may depend on colour or movement alone.
- **FR-011**: Stopping something in the menu MUST be confirmed, and only the key Y does it; Enter does nothing there. Commands don't ask.
- **FR-012**: Text from outside, such as file names and FFmpeg's messages, MUST be cleaned of control characters, line breaks and characters that turn the direction of text before it is shown or logged.
- **FR-013**: The service MUST write a log of at most 3 MB. It holds starts, ends and problems, and jobs by their number, but no names, options, addresses or messages of FFmpeg, because they can contain passwords.
- **FR-014**: A service of another version MUST still be recognised, asked for its state and stopped.
- **FR-015**: The job list survives the end of the service; see [spec 006](../006-saved-jobs/spec.md), which replaced "The job list starts empty with every service".
- **FR-016**: Failures MUST be explained in words for users of the program, not with core's advice for Java programmers.
- **FR-017**: A request that names a job MUST only reach a job of the same run of the service, so that job 7 is never mistaken for another job 7 after a restart.
- **FR-018**: Stopping the service MUST be answered at once. While it stops, it MUST still tell its state, and whoever wants to start it MUST wait for the end and then start a new one.
- **FR-019**: If jobs were interrupted because a service ended without being asked to, whoever starts the next one MUST be told.

## Success Criteria

- **SC-001**: Someone who has never used it converts a film from the menu without reading instructions.
- **SC-002**: The menu is ready within 2 seconds if the service must start, and within 1 second otherwise.
- **SC-003**: 20 starts at once leave one service, 100 times in a row.
- **SC-004**: After stopping the service, no process of it is left.

