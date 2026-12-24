# Research

Tested on 2026-12-23 with FFmpeg 9.1 and Java 25 on Windows 11, using small generated files. Linux and older FFmpeg versions were not tested.

## Stopping

**Findings**

- `q` on stdin ended a run in 0.14 seconds with exit code 0, and the MP4 was playable.
- Closing stdin does not stop FFmpeg.
- `Process.supportsNormalTermination()` is false on Windows, so `destroy()` kills at once there.
- Chocolatey's `ffmpeg.exe` is a launcher. The real FFmpeg is its child, so killing only the process Java started would leave FFmpeg running.
- After `Runtime.halt`, FFmpeg kept running.

**Decision**: `q`, then terminate where the system supports it, then kill all descendants and the process itself.

**Which processes may be killed**: Windows uses process IDs again. After a parent has ended, `Process.descendants()` in Java 25 also lists programs whose own, older parent once had the same ID. An early version of this code killed unrelated programs that way. So children are only looked up while the process that Metopsis started is running, each must run the same program as its parent and not be older, and it is only killed if its start time and program are still the same. If that can't be proven, it is left alone, even if an FFmpeg stays behind, for example after its launcher was killed from outside before Metopsis saw the child. A wrapper script with another name than the real program, such as `run-ffmpeg` or `ffmpeg.cmd`, has no proven children either: asking politely with `q` still works if the wrapper passes its input on, but killing then ends only the wrapper.

**When a process is gone**: On Windows, `ProcessHandle.isAlive()` and `onExit()` say that a child has ended up to 7 ms before it lets go of its files (measured: 15 of 15 files still locked). After the end of its output, 0 of 15 were locked. So closing a run also waits for the end of the output, at most 5 seconds for each of the two streams.

**Rejected**: Terminate first (broken files on Windows). Native code to tie FFmpeg to the JVM (a different solution per system, for a rare case).

## Passing arguments on Windows

**Findings**: Spaces, non-ASCII characters, `&`, `|`, `%`, empty values and trailing backslashes arrive intact. Double quotes do not: `say "hi" now` arrived as `say hi now`, and `a"b` swallowed the arguments after it. Escaping such arguments first, by the standard Windows rules, fixed all 14 test values, both through the launcher and directly.

Java has a stricter mode, `-Djdk.lang.Process.allowAmbiguousCommands=false`. There it handles quotes correctly by itself, and refuses escaped ones. Only a value that both starts and ends with a quote still goes wrong.

**Decision**: On Windows, escape arguments that contain a double quote just before starting the process. In the stricter mode, pass them on as they are, and reject a value that starts and ends with a quote, with a clear message. `arguments()` always shows the original values.

**Rejected**: Refusing quotes (filters such as `drawtext` need them).

## Success and failure

**Findings**: A missing input, an unknown encoder and an existing output with `-n` all log a fatal line and give an exit code other than 0. Damaged input logged errors, but still exited with 0.

**Decision**: Failure is an exit code other than 0 or a fatal line. FFmpeg 9.1 never gave exit code 0 with a fatal line in these tests, but FFmpeg 6.1.1 does for an output that exists, with `-n`, and then reports no progress. So the rule stays for runs without progress. Error lines of a successful run go into the result.

**Rejected**: Treating every error line as failure. FFmpeg logs small, repaired glitches at that level.

## Reading ffprobe's output without a dependency

**Decision**: A small package-private JSON reader, about 150 lines, that turns the text into maps, lists and strings. A separate class turns those into records.

**Rejected**

- Jackson or Gson: a large dependency, and a common source of version conflicts, for one fixed format.
- ffprobe's `flat` output: simpler to read, but it changes names. The tag `MY_KEY.X` became `MY_KEY_X`.
- Regular expressions: they break on nested data and escaped quotes.

## Types instead of text

**Findings**: Every codec in the enums except DVD and PGS subtitles was encoded with FFmpeg 9.1 and recognised again by ffprobe. FFmpeg ignored `-crf` for MPEG-2 and still exited with 0, so a wrong setting can go unnoticed. `libsvtav1` is missing from this computer's FFmpeg, while `libaom-av1` is there.

**Decision**: Plain enums for codecs, plus `videoEncoder(String)` and `audioEncoder(String)` for the rest.

| Option | For | Against |
| --- | --- | --- |
| Enum and a separate method | The IDE lists the codecs, no extra type, and text is visibly the exception | Two methods for one idea |
| Enum implementing a sealed interface, plus a record for other encoders | One method takes both | Two more types per kind of codec, and the IDE no longer lists the codecs directly |
| Record with constants | One type | Not an enum: no `switch`, and text looks as normal as the constants |

**Optional streams**: `-map 0:s?` on a file without subtitles, with no other map, exited with 0 and wrote the video and audio instead. So `map` is strict, `mapIfPresent` is explicit, and an output needs at least one strict map.

**AV1 speed**: with `libaom-av1` at its default speed, one second of 720p video was not finished after 15 seconds. `-cpu-used 6` makes it usable.

**What stays text, and why**: codec names, pixel format names and container names that ffprobe reports, because new ones appear with every FFmpeg version; tags and languages, because the file's author wrote them; and channel layouts, because there are too many and nothing here compares them.

## Slow listeners

**Decision**: The thread that reads stdout only stores the latest progress. The listener runs on its own virtual thread and takes the latest value when it is ready.

**Rejected**: Calling the listener from the reading thread. A slow listener would fill the pipe and block FFmpeg.

## Threads that read the pipes

**Findings**: A virtual thread that waits for process output blocks the real thread beneath it. With only one such thread available, another virtual thread waited 2.5 seconds. Java adds more by default, up to 256.

**Decision**: The two readers are ordinary daemon threads. Many runs at once then can't slow down the host application's virtual threads.

## Stopping FFmpeg when the JVM exits

**Decision**: Each run adds its own shutdown hook and removes it when it ends. Both calls throw once the JVM is shutting down: a run that is ending ignores that, and a new run is refused.

**Rejected**: One static list of running processes, as in the old project. That is hidden global state, which the constitution rules out.
