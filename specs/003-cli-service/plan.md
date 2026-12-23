# Implementation Plan: CLI service

**Feature**: `003-cli-service` | **Date**: 2026-12-23 | **Spec**: [spec.md](./spec.md)

## Summary

One program, `metopsis`, in two roles. The service is a process without a window that owns the one `JobEngine` of the user. The menu and the commands are short-lived clients that connect to it, ask one thing and get one answer.

```text
metopsis (menu) ───┐
metopsis start ────┤  socket in the user's folder   ┌─ service ─ JobEngine ─ FFmpeg
metopsis stop ─────┘ ─────────────────────────────> │
```

## What was tried on this PC

Throwaway programs outside the project, on Windows 11 with Java 25.

| Question | Result |
| --- | --- |
| Do Unix domain sockets work in Java on Windows? | Yes. One request on a new connection takes 0.3 ms. |
| Does Windows protect the socket file? | Yes. With the right to write taken away, connecting failed with "Permission denied". |
| Who has access to a file in the user's folder? | The user, the system and administrators. |
| How long may the path be? | 100 characters work, 107 don't. |
| Eight services at once? | One got the lock, seven ended at once. |
| After a crash? | The lock was free, the socket file was still there. Deleting it and starting again worked. |
| Until a new service answers? | 70 to 90 ms, without the engine. |
| Does the service keep the output of its starter open? | No, if started with `javaw` and its streams sent elsewhere. A script that captured the output went on. |
| Does it outlive its starter? | Yes, when the starter ended. Closing the terminal window could not be tried here; `javaw` belongs to no window, so it should make no difference. |
| Does a window pop up for the programs it starts? | No. |
| Does JLine see arrow keys on Windows? | JLine 3.30 recognises the console, its size and its keys, without a DLL. JLine 4.7.1, which is used, also passed on Ctrl+C, resizing, é and all signs of the menu, and left the screen as it was. |
| Can pasted text be recognised? | Not by its marks, because the Windows console removes them. It arrives within milliseconds, so the speed tells. |
| Can the older console window be recognised? | By the class of its window. The variable of Windows Terminal is missing when that opens as the default terminal. |
| Who can enter the folder of the service? | With an access list for the user alone, the folder, the socket and all files belong to the user and name nobody else. |
| Do many starts at once leave one service? | At first a slow one could come up after the fast one was stopped already. Now each starter waits until its own process is the service or has ended. |
| How large is a folder with its own Java? | 32 MB with only the base module. It started in 190 ms, a jar in 60 ms. |

Not tried: another user connecting, administrator rights, logging out, sleep, being killed, closing the terminal window, Linux, macOS.

## Decisions

The reviewer ruled on these on 2026-12-23. The owner can overrule each one.

1. **Unix domain socket**, not TCP on 127.0.0.1 with a secret. The system itself decides who may connect, and there is no port or secret to leak. That a second Windows account can't connect follows from the access list, but was not tried, because it would need a new account on the owner's PC.
2. **`.metopsis` in the home folder on every system**, or the folder in `METOPSIS_HOME`. The usual places differ, and `XDG_RUNTIME_DIR` is missing in cron and some SSH sessions, which would give two services. The variable helps with homes on a network and paths over 100 characters.
3. **Java's `DataOutputStream` with our own records**, not JSON. There are few messages, and it needs no library. Text is sent as a length and UTF-8, because `writeUTF` fails above 65,535 bytes.
4. **The menu asks once a second.** That costs 0.3 ms; pushing changes would only add state. Between two answers the menu draws 8 times a second, with the bars moving on from the last answer towards the newest one.
5. **The client sends typed choices, and the service builds the command.** Either codecs or expert options, as a sealed type. The codecs come with an optional limit for the picture size. Expert jobs go through `FFmpegCommand.raw`, which also rejects options that Metopsis sets itself.
6. **The service reads the input's length**, in a request of its own that may take 30 seconds. A client may not find FFmpeg although the service was told where it is.
7. **Full paths in expert options.** A working folder in core isn't worth it for this one case.
8. **`service stop` refuses while jobs aren't finished**, unless `--stop-jobs` is given. Checking and closing are one step, so that no job slips in between.
9. **Only the greeting, the state and the stop stay the same for ever.** Client and service come in one package.
10. **The client tries to connect until it works, and watches the process it started**, whose exit code says why it failed.
11. **Options that differ from the running service are an error**, but only those that were typed.

## Design

**Starting.** A client checks the folder and connects. If nobody answers, it starts the service with the same Java, detached and with its streams sent away. The service takes a lock on `service.lock`, deletes a socket file that was left, looks for FFmpeg, opens the socket and creates the engine. The system frees the lock even after a crash. Its exit codes tell the client "another one has the lock", "no FFmpeg" or "something else, see the log". If another one has the lock, the client goes on trying to connect, and starts again if the lock becomes free, for 10 seconds in total.

**Its own session.** On Linux and macOS, Ctrl+C in a terminal reaches every process that was started from it, so also the service and FFmpeg. So the service first calls `setsid` through Java's foreign function API. On Windows `javaw` belongs to no console. This must be tested in real terminals before the rest is built.

**Trust.** A job runs FFmpeg with any options, and FFmpeg reads and writes files. So whoever can connect can do whatever the user can. There are no lesser rights. The folder is for the user alone: mode 700 on Linux and macOS, an access list for the user alone on Windows. Client and service check its owner and rights each time, without following links, and refuse if anyone else has any access. Only administrators and the system can always get in. With administrator rights or as root the service refuses to start, because every program of the user could then use those rights through it.

**Talking.** One request and one answer for each connection. Each message starts with its length, at most 1 MB. A greeting comes first, with a fixed number that marks Metopsis, the version of the greeting, the version of the program and an identity of this run of the service. The requests are a sealed type: `State`, `Probe`, `Submit`, `Jobs`, `JobDetails`, `StopJob`, `StopAll`, `StopService`. `Jobs` answers with short rows, so that thousands of waiting jobs fit. Each connection has a virtual thread, and a timer that closes it, because Java has no time limit for these sockets.

**What the service knows beyond the engine.** For each job its own number, input, output, choices and length, because a `JobSnapshot` has none of them. One class keeps them and drops them with the job. It is the place for saving jobs later.

**Stopping.** The service answers "stopping", closes the engine, which can take about 25 seconds, and meanwhile only answers `State`. Then it removes the socket and its state file and ends. The client waits for that.

**Hanging, crashing, being killed.** `service.state` holds the process number, start time and computer name, in a file apart from the lock, because Windows doesn't let others read a locked file. If the service doesn't answer, the menu names that process; Metopsis never ends it. If the file is still there although the lock is free, the last service ended without being asked to. Core ends FFmpeg only when Java exits in an orderly way, so an FFmpeg can be left then. The next service can't prove that it was ours and leaves it alone.

**Logging out and sleep.** On Windows, logging out ends the service and FFmpeg without a warning; files being written may be unusable. On Linux the service often goes on, depending on the system's settings. During sleep everything pauses and goes on afterwards; jobs that read from a network may fail.

**Log.** `service-0.log` and two older ones, 1 MB each, with `java.util.logging`, fixed at the level INFO, because core writes whole command lines at a lower one.

**Classes.** `Main` reads the command line. `ServiceProcess` starts and finds the service. `Service` answers requests. `ServiceJobs` keeps the jobs. `Client` asks. `Wire` turns messages into bytes. The menu is one class for each screen, which turns state into lines of text, and one that draws lines and reads keys. So screens can be tested as text.

**Left out**: a real Windows service or systemd unit, starting with the computer, ending when idle, several users, other computers, a password, changing the order of jobs, saved jobs, live error lines, translations.

## Dependencies

All for `metopsis-cli` only. Users of core and engine never get them.

| Library | For | Size | Without it |
| --- | --- | --- | --- |
| JLine 4.7.1, `jline-terminal` and `jline-terminal-ffm` | Arrow keys, colours, size of the terminal | 526 KB | Only the menu with numbers, or our own calls into Windows and POSIX, which is the hardest part to get right |
| picocli 4.7.7 | Commands, options, help | 418 KB | About 200 lines of our own, with our own help text and mistakes |
| slf4j-jdk14 2.0.20 | Brings the log of core and engine into the service log | about 10 KB | A small adapter of our own |

## Packaging

| | Folder with jars and a start script | Folder with its own Java (`jpackage`) |
| --- | --- | --- |
| Needs Java 25 | Yes | No |
| Size | about 2 MB | 35 to 45 MB, estimated from 32 MB for the smallest |
| Build | One for all systems | One on each system |
| Windows | `metopsis.cmd`; `%` and `^` in options need care, and Ctrl+C asks "Terminate batch job (Y/N)?" | `metopsis.exe`; unsigned, so Windows may warn |

Either way, the service must be stopped before its folder is replaced by a new version.

Recommendation: the folder with a start script now, `jpackage` when it is released to others.
