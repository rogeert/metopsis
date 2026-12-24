# Metopsis CLI

A small program to try the library by hand: a menu, and commands for scripts. Projects don't need it; they use the [library](../README.md). It needs Java 25 and FFmpeg, as the library does.

## The menu

In the folder above:

```powershell
.\mvnw package -DskipTests
.\metopsis-cli\target\metopsis\metopsis.cmd
```

The folder `metopsis-cli/target/metopsis` is the whole program. Copy it anywhere, and add it to the `PATH` to call it `metopsis`. On Linux and macOS, build with `./mvnw package -DskipTests` and use `sh metopsis` in the same folder.

Pick a file, pick a goal, and the job runs. The jobs go on when the menu is closed, because a service in the background does the work; it starts by itself. It can only be used by you, and keeps its files in `.metopsis` in your home folder, or in the folder that `METOPSIS_HOME` names.

The list of jobs survives the end of the service and a restart of the PC. When Metopsis starts again, jobs that were waiting go on. A job that was running is shown as interrupted, and only runs again if you say so. If you stop the service yourself, waiting jobs are cancelled. The list holds the names, addresses and FFmpeg options of the jobs as you gave them, also passwords in them, in a folder that only you can open. An older Metopsis can't read the list of a newer one, says so and leaves it alone. `metopsis clear` takes finished jobs off it; a damaged list that was put aside, `jobs-damaged.dat`, you delete yourself.

## Commands for scripts

The commands do the same as the menu:

```sh
metopsis start holiday.mkv holiday.mp4 --wait
metopsis start holiday.mkv holiday-stream --hls
metopsis audio holiday.mp4 holiday.mp3
metopsis thumbnail holiday.mp4 holiday.jpg --at 1:30
metopsis thumbnail holiday.mp4 holiday.jpg --count 12
metopsis trim holiday.mp4 beach.mp4 --from 2:00 --to 5:00
metopsis join beach.mp4 party.mp4 --output all.mp4
```

`--graphics-card` works with `start`, `trim` and `join`. Then there are `metopsis list`, `metopsis status 7`, `metopsis stop 7`, `metopsis clear`, `metopsis service stop`. `metopsis --help` tells more. In the menu, `G` on the list of goals switches to the graphics card.

An output that exists is only replaced with `--replace`.

`UnsupportedClassVersionError` or `Unrecognized option` at the start means that an older Java was found: set `JAVA_HOME` to Java 25, which goes before the `PATH`.
