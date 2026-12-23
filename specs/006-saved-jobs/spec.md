# Feature Specification: The Job List Survives a Restart

**Feature**: `006-saved-jobs`

**Created**: 2026-12-23

**Status**: Accepted by the owner on 2026-12-23

**Input**: The owner accepted the graphics card piece with "Proceed", in answer to: "Once you accept, I suggest making the job list survive a restart of the service, because right now it starts empty every time." This replaces FR-015 of [spec 003](../003-cli-service/spec.md), "The job list starts empty with every service".

## How it looks

Someone adds five films, the PC restarts for an update, and they open Metopsis the next morning:

```text
 ⠋ Metopsis                                  ● 1 running   ○ 1 waiting   ✓ 1 done
 ──────────────────────────────────────────────────────────────────────────────

   + New job

   NOW
   9  concert.mkv           ━━                           4 %  12 min left

   NEXT
  10  interview.wav         ○ waiting      next

   FINISHED
▌  8  holiday.mkv           ! interrupted  started yesterday
   7  intro.mov             ✓ done         yesterday, took 2 min

   More ...

 The service ended unexpectedly. 1 job was interrupted: choose it and press R.
 ──────────────────────────────────────────────────────────────────────────────
  ↑↓  move   Enter  details   R  run again   N  new job   Q  quit
```

The details of the interrupted job:

```text
   holiday.mkv

   ! interrupted
     The service ended before the job did. The file may be incomplete.

   Started    yesterday at 23:14
   From       C:\Videos\holiday.mkv
   To         C:\Videos\holiday.mp4
   Settings   H.264, normal quality; AAC
```

If its FFmpeg still runs, because only the service was ended:

```text
   ! interrupted
     The service ended, but FFmpeg is still writing the file: process 18244.
     Metopsis leaves it alone. Wait for it before you use the file.
```

A streaming folder says "The folder can't be played", because Metopsis itself writes its main file at the end.

For scripts:

```text
> metopsis list
 7  completed        -  intro.mov
 8  interrupted      -  holiday.mkv
 9  running        4 %  concert.mkv
10  waiting          -  interview.wav

> metopsis status 8
Job 8: holiday.mkv
State:    interrupted, started yesterday at 23:14
...

> metopsis clear
2 finished jobs were taken off the list. Their files stay.

> metopsis start concert.mkv concert.mp4 --wait
Job 9 is waiting: concert.mkv
The service has ended before job 9 did. To see what became of it: metopsis service start,
then metopsis status 9. Jobs that were waiting go on then.
```

In the menu, "More" has the new line "Clear finished jobs", and "Stop the service" no longer says that it forgets the list.

If the file can't be read:

```text
 The saved list of jobs is damaged, so the list starts empty.
 The damaged file was kept: C:\Users\roger\.metopsis\jobs-damaged.dat
```

## Facts this rests on

- A service that is killed leaves its FFmpeg running. Tried on Windows with a test program and FFmpeg 9.1: both an MP4 and an MKV went on for the 9 seconds that were left, and were then complete and playable. So the file of an interrupted job can be incomplete, still growing, or complete. The same on Ubuntu with a current FFmpeg. A streaming folder is never complete then, because Metopsis writes `master.m3u8` itself.
- When a PC restarts, everything ends, and files stay as they are.
- An orderly end of the service stops all jobs through core. That is `service stop --stop-jobs`, or the menu.
- The state of a job reaches a listener shortly after it changed. So a list saved by a listener can be behind: it can say "waiting" although FFmpeg was just started.
- A job is an `FFmpegTask` in the engine, which can't be saved. The service can make it again from what the client sent (`NewJob`). For `--hls` and `--graphics-card` it must ask FFmpeg first, which takes up to 40 seconds.
- The core command refuses an existing output unless replacing was chosen. That isn't enough here: FFmpeg creates the output only once it has read the input, so two can start with the same output and both report success. And FFmpeg doesn't check names such as `s-%03d.png` at all; it replaces them even with `-n`.
- When Java exits without being asked to by a client, for example because Linux shuts down, core stops FFmpeg. The engine then reports the jobs as stopped or cancelled, just as if the user had wanted it
- Inputs can be addresses with passwords or tokens, and FFmpeg options too. The log therefore names neither. The folder of the service is only open to its user.
- `State` and `StopService` must stay readable for all versions.

## Decisions

All by the reviewer on 2026-12-23. The tests behind them were run with small clips on Windows.

| # | Question | Ruling | Reason |
| --- | --- | --- | --- |
| 1 | Who saves? | The CLI alone. | A recipe with a `JobListener` for library users would have the gap of decision 6. |
| 2 | Jobs that waited, after a crash or a restart of the PC | They go on by themselves. | That is why people queue films. What was running never restarts by itself, so a film that crashes the PC can't do it again and again. |
| 3 | An orderly stop with unfinished jobs | As before: running ones are stopped, waiting ones cancelled. Both come back as history. | The user said "stop the jobs". Starting them at the next opening of the menu would be a surprise. |
| 4 | How is an interrupted job shown? | As a state of its own in the CLI, `JobStatus.INTERRUPTED`. | The engine can never report it, so in `JobState` it would mislead users of the library. |
| 5 | Its file | It stays under its name; Metopsis never calls it done. | Another name until the end breaks outputs such as `thumbs-%03d.png`, and needs a renaming in core that can fail after hours. |
| 6 | "Waiting" in the list, but perhaps started | The service keeps the queue itself and gives the engine a job only when a turn is free. It saves "started" before that. | Only then is it certain that nothing starts twice. A hook in the engine would run under its lock, and the two locks would be taken in both orders. |
| 7 | An FFmpeg that outlived its service | Its process ID and start time are saved. While that very process runs, the list says so, and its output is in use. It is never ended. | Otherwise `--replace` could write into the same file, and call the result done. |
| 8 | How is the file written? | The whole list, to a temporary file that is forced to the disk and then takes the place of the old one. | 100 kB take about 2 ms. |
| 9 | Format | `RecordCodec`, with a mark, a version, a length and a checksum. Its records are its own and never change once released. | Without a checksum, 554 of 1408 changes of a single bit were read as another job. The messages change with every piece. |
| 10 | A file that can't be used | Damaged: put aside, start empty, say so. From a newer version, or unreadable: the service doesn't start and says why. | A start would replace a list that is still good. |
| 11 | Saving fails | Nothing starts that couldn't be saved. New jobs are refused, waiting ones wait, running ones go on. The menu and `list` say so. Tried again every 10 seconds. | An end that wasn't saved comes back as "interrupted", which is safe. |
| 12 | How many finished jobs are kept? | 100, with those of earlier runs. | As before. |
| 13 | Clearing | `metopsis clear`, and "Clear finished jobs" under "More". The menu asks first. | Single jobs aren't worth another key. |
| 14 | Passwords | Saved as they are, in the private folder. The README says so. | "Run again" needs them. |
| 15 | Job numbers | They go on, also after clearing. Only a damaged list starts at 1. | |
| 16 | `--wait` when the service ends | Exit code 1, and how to look later. Also if the next service is already running. | |
| 17 | Jobs that must ask FFmpeg first | When their turn comes, on one thread, without the lock. | It is the same way as in decision 6. |
| 18 | A waiting job that can't be made again | It fails with the reason. | "Run again" works. |

More rules:

- A stop that no client asked for isn't "stopped": a job that ran is interrupted, and one that waited is still waiting.
- When a job is added, the list also keeps whether its output existed, with size and time. If that is different when its turn comes, the job fails with "A file with this name was made, changed or deleted meanwhile." This is looked at last, after the graphics card was asked. An existing output is replaced only if it existed when the job was added and replacing was chosen.
- A job that a client stopped or took off is saved as such before the answer. If that fails, `metopsis stop` and `metopsis clear` say that it may come back. When the whole service is stopped, it tries 5 times, and only its log tells of a failure.
- An exit that nobody asked for leaves a job that ran as running in the file, exactly as a kill does. So the next service reports both in the same way.
- If it isn't known whether an FFmpeg still writes an output, that is saved too, and the output stays in use until the job is cleared.
- A path that the system can't use at the moment, for example because of another character set, counts as a list that can't be read.
- Only the user may read the file, also on its own (mode 600), because a backup can carry it out of the private folder.
- FFmpeg 6.1 that is stopped before it has written anything ends with an error. Such a job is "aborted", not "stopped", because its file can't be played.
- A process is the saved one only if its ID and its start time match, with 2 seconds of tolerance, because Linux works the start out from a clock in whole seconds.
- The service reports an unexpected end only if a job was interrupted. Otherwise every restart of a Windows PC would look like a crash.

New in the libraries: `FFmpegRun.process()` and `Job.process()`. They give an `FFmpegProcess`, which is only an ID and a start time. The reviewer had ruled for a `ProcessHandle`, but that can end a process, and a test forbids the engine to use such classes.

## Limits

- After the service was killed, FFmpegs that go on don't count. So more can run at once than `--jobs` allows, until they end.
- The options `--jobs` and `--ffmpeg` of the service aren't saved.
- "Stop the jobs and restart the service", which an update needs, cancels waiting jobs.
- If FFmpeg was started through a launcher, as Chocolatey does, the saved process is the launcher. If somebody ends only that, the real FFmpeg goes on unseen.
- An interrupted film can look normal in a file manager.
- When Linux shuts down, FFmpeg can be told before Metopsis. The job then shows as failed.
- For a series such as `s-%03d.png`, the list keeps the size of all its files together and the latest time. What spec 001 calls "not protected" isn't noticed.
- A series and a single file, or two different series, aren't compared with each other. The later one finds the files of the earlier one and fails, unless both run at the same moment. A job can also read a picture that a running series is about to replace.

## The key `R`

"Run again" opens the goals with the old settings selected, and suggests the folder and name of the old job. A file that exists stays: the new one gets a number, or `C` and the old name lead to the question before replacing. A file that an FFmpeg may still be writing counts as taken. It holds for failed and stopped jobs too, and for "Choose myself" and FFmpeg options.

The name is made from the input, as for a new job, if another goal is chosen, if the old folder can't be written, or if the old options contain `-strftime`: nobody can tell which files that would replace. The old name of a series, such as `s-%03d.png`, is suggested, and gets a number if any of its files exists. The reviewer ruled so, because a failed job often needs another choice, and an incomplete file may turn out to be complete.

## Left out

Going on in the middle of a film; starting the service with the PC; a list for several users; moving the list to another PC; a schedule; the percentage at which a job was interrupted.
