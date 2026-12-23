# Feature Specification: CLI service

**Feature**: `003-cli-service`

**Created**: 2026-12-23

**Status**: Waits for the owner. No code yet.

**Input**: Owner: "The cli I want it to have a menu where I can start, stop, check state jobs. it must be like a service." Decided on 2026-12-23: "Accept, show the menu first". This piece is `metopsis-cli`.

## The menu

`metopsis` opens the menu. Everything below is drawn for a terminal of 80 columns. `>` marks the selected line, which is also shown in reverse colours. Up and Down move it, Enter chooses, Esc goes back. Letters in the last line are shortcuts. The menu refreshes every second.

### 1. Main menu

Without jobs:

```text
 Metopsis 0.1.0                                                service running

   No jobs yet.

 > Start a job
   Service
   Quit

 Up/Down move   Enter choose   Q quit
```

With jobs. The selection moves through the jobs and the actions below them:

```text
 Metopsis 0.1.0                                2 running, 1 waiting, 4 finished

    3  wedding.mov          completed   14:02, took 6 min
    4  old-tape.avi         failed      No space left on device
    5  concert.mkv          stopped     14:31, after 2 min
    6  podcast.wav          completed   14:40, took 9 s
 >  7  holiday.mkv          running     [#########------]  62 %   4 min left
    8  drone-4k.mp4         running     [##-------------]  11 %  38 min left
    9  interview.mov        waiting     next

   Start a job
   Stop all jobs
   Service
   Quit

 Up/Down move   Enter details   N new job   S stop   Q quit (jobs go on)
```

The selection stays on its job when the list moves. If there are more jobs than lines, the list scrolls, and its first or last line says how many are hidden:

```text
    ... 93 more above
```

### 2. Start a job

Each step replaces the one before; answers stay visible above.

```text
 Start a job                                                          Esc cancel

 Input file:  C:\Videos\holiday.mkv_

 Tab completes a file name. You can also drag a file into this window.
 An address such as https://example.com/live.m3u8 works too.
```

The input is checked at once. If that fails, the reason appears and the name can be changed:

```text
 Input file:  C:\Videos\notes.txt_
              This is not a media file, or it is damaged.
```

Otherwise its content helps to choose:

```text
 Start a job                                                          Esc cancel

 Input file:  C:\Videos\holiday.mkv
              1 h 24 min, 1920x1080 MPEG-2, 2 audio tracks, 6.8 GB
 Output file: C:\Videos\holiday.mp4_

 The ending decides the format: .mp4, .mkv or .mov, and .m4a for sound only.
 Any other format works with the choice Expert.
```

```text
 Start a job                                                          Esc cancel

 Input file:  C:\Videos\holiday.mkv
              1 h 24 min, 1920x1080 MPEG-2, 2 audio tracks, 6.8 GB
 Output file: C:\Videos\holiday.mp4

 Video
 > H.264          plays everywhere
   H.265          smaller file, slower, needs a newer player
   Copy           no change, very fast
   No video       only the sound
   Expert         type FFmpeg options yourself

 All audio tracks are kept. Subtitles are not; use Expert for them.
```

```text
 Quality                                    Audio
   High           larger file               > AAC            plays everywhere
 > Normal                                     Opus           smaller, for .mkv
   Small          smaller file                Copy           no change
                                              No audio
```

Quality is only asked for H.264 (CRF 18, 23 or 28) and H.265 (CRF 20, 25 or 30). Only choices that fit the ending of the output are offered. Each list comes alone, one after the other; they are side by side here to save space. "Expert" asks for one line instead of all lists:

```text
 Start a job                                                          Esc cancel

 Input file:  C:\Videos\holiday.mkv
              1 h 24 min, 1920x1080 MPEG-2, 2 audio tracks, 6.8 GB
 Output file: C:\Videos\holiday.mp4

 FFmpeg options: -c:v libx264 -crf 20 -vf scale=1280:-2 -c:a copy_

 They go between the input and the output. Use full paths for other files.
```

Spaces separate the options. Double quotes keep spaces together: `-metadata title="My film"`. A backslash is an ordinary character, so Windows paths can be typed as they are.

If the output exists, this comes right after its name:

```text
 C:\Videos\holiday.mp4 already exists (1.2 GB, from 21 December 2026).

 > Choose another name
   Replace it when the job starts
```

At the end:

```text
 Start a job                                                          Esc cancel

 Input:   C:\Videos\holiday.mkv
 Output:  C:\Videos\holiday.mp4   (replaces the existing file)
 Video:   H.264, normal quality
 Audio:   AAC

 2 jobs are running, so this one waits for its turn.

 > Start
   Change something
   Cancel
```

Then the main menu comes back, with the new job selected.

### 3. Details of a job

A job that is running:

```text
 Job 7: holiday.mkv                                                     Esc back

 State:    running since 14:52
 Progress: [########################----------------]  62 %   about 4 min left
           52:18 of 1:24:10, 7.3 times playing speed, 812 MB written
 Input:    C:\Videos\holiday.mkv
 Output:   C:\Videos\holiday.mp4
 Settings: H.264, normal quality; AAC

 > Stop this job
   Back
```

A job that failed:

```text
 Job 4: old-tape.avi                                                    Esc back

 State:    failed at 14:22, after 3 min
 Reason:   FFmpeg ended with an error (exit code -28). It says:
           Error writing trailer of D:\Tapes\old-tape.mp4:
           No space left on device
 Input:    D:\Tapes\old-tape.avi
 Output:   D:\Tapes\old-tape.mp4
 Settings: H.264, high quality; AAC

 > Start again with other settings
   Back
```

The other endings:

```text
 State:    completed at 14:02, after 6 min
 State:    completed at 14:02, after 6 min, but FFmpeg reported errors:
 State:    stopped at 14:31, after 2 min. The file ends early, but plays.
 State:    aborted at 14:31. FFmpeg did not finish the file; it may not play.
 State:    cancelled at 14:31, before it started. Nothing was written.
```

The length of some inputs is unknown, such as a live stream, and expert options can change it, such as `-t 60`. Then there is no bar and no time left:

```text
 Progress: 52:18 so far, 1.0 times playing speed, 812 MB written
```

### 4. Stopping

One job:

```text
 Stop job 7, holiday.mkv? It is 62 % done.
 The file stays, but ends there. You can't continue it later.

 > Keep it running
   Stop it
```

All jobs:

```text
 Stop all jobs? 2 are running and 1 is waiting.
 The files of running jobs stay, but end early. Waiting jobs are cancelled.

 > Keep them
   Stop all 3
```

"Keep" is always selected first. A job that is stopping shows this in the list, until FFmpeg has finished the file:

```text
 >  7  holiday.mkv          stopping    finishing the file ...
```

### 5. The service

```text
 Service                                                                Esc back

 State:    running since 23 December, 09:14 (process 18244)
 Version:  0.1.0
 FFmpeg:   9.1-essentials_build-www.gyan.dev
 Jobs:     2 running at once at most; 2 running, 1 waiting, 4 finished
 Log:      C:\Users\roger\.metopsis\service.log

 > Stop the service
   Back
```

Stopping it while jobs run:

```text
 Stop the service? 2 jobs are running and 1 is waiting.
 All of them are stopped, and the list of jobs is lost.

 > Keep it running
   Stop the jobs and the service
```

```text
 Stopping. FFmpeg is finishing 2 files ...
```

```text
 Service                                                                Esc back

 State:    not running

 > Start the service
   Back
```

After the user has stopped the service, the menu doesn't start it again by itself.

### 6. When something is wrong

The service isn't running. The menu starts it by itself; this shows for a moment:

```text
 Starting the service ...
```

It doesn't start:

```text
 The service can't start: C:\Users\roger\.metopsis can't be written.
 Give yourself access to that folder, or name another one in the environment
 variable METOPSIS_HOME.

 > Try again
   Quit
```

It doesn't answer:

```text
 The service doesn't answer. It is process 18244, started today at 09:14.
 Wait a moment. If that doesn't help, end this process in the Task Manager;
 its jobs are lost then, and FFmpeg may go on running.

 > Try again
   Quit
```

It ended without being asked to. This shows in an open menu, or once in the next one:

```text
 The service has ended unexpectedly. The list of jobs is lost, and files that
 were being written may be incomplete.
 If FFmpeg is still running, it isn't under control any more: check it yourself.
 The log: C:\Users\roger\.metopsis\service.log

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

### Without cursor control

This part is optional: the owner decides whether the first version has it. Without it, `metopsis` says in such a terminal that the menu can't be shown there, and lists the commands.

If the terminal can't move the cursor, or with `metopsis --plain`, the same menu is a dialogue with numbers. It suits screen readers too. Nothing is redrawn; an empty line refreshes.

```text
Metopsis 0.1.0. The service is running.

Jobs:
  7  holiday.mkv    running   62 %, 4 min left
  8  drone-4k.mp4   running   11 %, 38 min left
  9  interview.mov  waiting   next

1 Start a job   2 Details   3 Stop a job   4 Stop all   5 Service   6 Quit
Choice (Enter refreshes): 3
Which job? 7
Stop job 7, holiday.mkv? It is 62 % done. (y/N): y
Job 7 is stopping.
```

If input or output isn't a terminal at all, `metopsis` alone prints the help and ends with exit code 2, so that a script never waits for a key.

## Commands for scripts

```text
> metopsis start holiday.mkv holiday.mp4
Job 7 started: holiday.mkv

> metopsis start holiday.mkv small.mkv --video h265 --quality small --audio opus
Job 8 is waiting: holiday.mkv

> metopsis start holiday.mkv tablet.mp4 --replace -- -vf scale=1280:-2 -c:a copy
Job 9 is waiting: holiday.mkv

> metopsis start concert.mkv concert.mp4 --wait
Job 10 is waiting: concert.mkv
Job 10 completed: C:\Videos\concert.mp4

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
The service can't stop: 2 jobs are running and 1 is waiting.
Wait for them, or stop them too: metopsis service stop --stop-jobs

> metopsis service stop --stop-jobs
3 jobs were stopped. The service has ended.
```

| Command | What it does |
| --- | --- |
| `metopsis` | Opens the menu. `--plain`: without cursor control. |
| `metopsis start <input> <output>` | Adds a job. `--video h264\|h265\|copy\|none`, `--quality high\|normal\|small`, `--audio aac\|opus\|copy\|none`, `--replace`, `--wait`. FFmpeg options after `--` take the place of the first three. Without any: H.264, normal, AAC. |
| `metopsis list` | All jobs, in the order in which they were added. |
| `metopsis status [number]` | The service, or one job. |
| `metopsis stop <number>` or `--all` | Stops jobs, without asking. |
| `metopsis service start` | `--ffmpeg <folder>`, `--jobs <number>` at once. Fine if it already runs, unless these differ. |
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

## User Scenarios & Testing

### User Story 1 - Start, watch and stop jobs in a menu (Priority: P1)

**Why this priority**: It is what the owner asked for.

**Independent Test**: Drive the menu with keys through a simulated terminal and compare the screens.

**Acceptance Scenarios**:

1. **Given** no service, **When** the menu opens, **Then** the service starts and the menu shows no jobs.
2. **Given** a running job, **When** the menu is closed and opened again, **Then** the job has gone on and is listed.
3. **Given** a running job, **When** it is stopped and confirmed, **Then** it shows `stopping` and then `stopped`.
4. **Given** an output that exists, **When** a job is started, **Then** it is only replaced after being asked for.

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
- **FR-005**: A request MUST be answered within 5 seconds or reported as failed; checking an input may take 30. If adding a job isn't answered, the message MUST say that the job may exist and to look at the list first. One client MUST NOT hold up another.
- **FR-006**: A damaged, too long or unknown request MUST end only its own connection.
- **FR-007**: Input and output MUST be made absolute by the client, because the service runs in the Metopsis folder. Text with `://` is an address and stays as it is.
- **FR-008**: The output MUST NOT be the input, nor the input or output of a job that hasn't finished, also under another spelling or through a link. The service checks this in the same step in which it adds the job.
- **FR-009**: The percentage MUST come from the length of the input. Without one, or if expert options can change the length, there is none.
- **FR-010**: Everything that can be done in the menu MUST be possible with plain keyboard input.
- **FR-011**: Stopping something in the menu MUST be confirmed, with the harmless answer selected first. Commands don't ask.
- **FR-012**: Text from outside, such as file names and FFmpeg's messages, MUST be cleaned of control characters, line breaks and characters that turn the direction of text before it is shown or logged.
- **FR-013**: The service MUST write a log of at most 3 MB. It holds starts, ends and problems, but no options, addresses or messages of FFmpeg, because they can contain passwords.
- **FR-014**: A service of another version MUST still be recognised, asked for its state and stopped.
- **FR-015**: The job list starts empty with every service. Saving it later MUST only need a change in the class that keeps the jobs of the service. So that class, not the engine, gives out the job numbers.
- **FR-016**: Failures MUST be explained in words for users of the program, not with core's advice for Java programmers.
- **FR-017**: A request that names a job MUST only reach a job of the same run of the service, so that job 7 is never mistaken for another job 7 after a restart.
- **FR-018**: Stopping the service MUST be answered at once. While it stops, it MUST still tell its state, and whoever wants to start it MUST wait for the end and then start a new one.
- **FR-019**: A service that ended without being asked to MUST be reported by the next menu or command, once.

## Success Criteria

- **SC-001**: Someone who has never used it converts a film from the menu without reading instructions.
- **SC-002**: The menu is ready within 2 seconds if the service must start, and within 1 second otherwise.
- **SC-003**: 20 starts at once leave one service, 100 times in a row.
- **SC-004**: After stopping the service, no process of it is left.

