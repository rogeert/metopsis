---
sidebar_position: 2
title: Running in production
---

# Running in production

## Processes and resources

- **Pools match the hardware.**
  - x264 and x265 use every core, so `cpu=1` (or 2 on a big machine);
  - NVENC is limited by the driver's session count, so `nvenc=3` on consumer cards;
  - VAAPI and QSV depend on the device.
- **Native memory is outside the heap.** Each FFmpeg process has its own memory, and a 4K decode can take
  gigabytes. Size the container for *heap + pools × FFmpeg*, not for the JVM alone.
- **Graceful stop.** Give the container at least `shutdownGrace` + 10 seconds to stop (Kubernetes
  `terminationGracePeriodSeconds`, `docker stop -t`). `close()` asks FFmpeg to finish its file before it
  escalates.
- **No orphans.** Executions are closed in try-with-resources, and a shutdown hook kills whatever is still
  running when the JVM exits. A `kill -9` of the JVM cannot be caught, though; under systemd, use
  `KillMode=control-group` so FFmpeg goes with it.

## Files

- **Write to a fresh output folder, or overwrite on purpose.** Handlers are rerun by retries, so every
  built-in task overwrites its own outputs. Don't point two jobs at the same folder unless they are track
  additions to one package; those are merged under a lock.
- **Network file systems.** The master playlist lock is an OS file lock (`FileChannel.lock`). It works
  locally and on most NFSv4 and SMB setups. With several machines writing one package, verify locking on
  your mount first.
- **Windows.** A file another process holds open cannot be replaced. An editor or a scanner that has
  `master.m3u8` open makes the master step fail; rerun the job once the file is closed.
- **Encryption keys.** Keep the key store outside the media root, readable only by the packaging process
  and your key server.

## Observability

- **The FFmpeg command** of each job is logged by `com.metopsis.engine.task.ffmpeg`, and also goes to the
  job's log tail.
- **FFmpeg's stderr** goes to `com.metopsis.ffmpeg`, one level below FFmpeg's own. Set that logger to
  `DEBUG` to see FFmpeg's `info` lines while you diagnose.
- **Metrics.** A listener can count events per status and time `Started` → `Succeeded`, and
  `engine.pools()` gives permits in use. Metopsis's server publishes these through Micrometer.
